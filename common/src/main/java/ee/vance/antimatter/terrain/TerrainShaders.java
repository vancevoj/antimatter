package ee.vance.antimatter.terrain;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceProvider;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Multi-draw variants of the chunk layer shaders, made from whatever shader is active for the layer (vanilla or a
 * resource pack's), so fog, light map, color modulator and every other uniform keep going through vanilla's
 * ShaderInstance. One textual change: {@code uniform vec3 ChunkOffset;} becomes a lookup of the section's camera
 * offset in a texture buffer, by the slot stored in each vertex. The values in that buffer are the exact floats
 * vanilla would upload as ChunkOffset, so {@code Position + ChunkOffset} computes the same numbers.
 * Stock instanced programs can instead combine an integral origin and a shared
 * camera fraction. This addition can round at the last bit.
 *
 * <p>If the source does not match (a pack wrote its own terrain shader differently), the layer gets no variant and
 * draws section by section with the vanilla shader (still from region storage, still exact).
 */
final class TerrainShaders {
    static final int OFFSET_UNIT = 15;
    /** Uniform block binding of the offsets in uniform block mode (terrain.uboOffsets). */
    static final int OFFSET_BINDING = 2;
    /** Uniform block binding of the per-draw offsets (terrain.drawId). */
    static final int DRAW_BINDING = 3;
    /** Entries one draw-index block holds (16 KB, the smallest GL_MAX_UNIFORM_BLOCK_SIZE): longer calls use the slot lookup. */
    static final int DRAW_ENTRIES = 1024;
    private static final Pattern DECL = Pattern.compile("uniform\\s+vec3\\s+ChunkOffset\\s*;");
    private static final String LIGHT_CLAMP = "clamp(uv / 256.0, vec2(0.5 / 16.0), vec2(15.5 / 16.0))";
    /** Vanilla's BLOCK attribute names plus the slot, so ShaderInstance binds AmSlot to location 5 before linking. */
    private static final VertexFormat SLOT_FORMAT = ee.vance.antimatter.plain.Formats.builder()
            .add("Position", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_POSITION)
            .add("Color", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_COLOR)
            .add("UV0", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV0)
            .add("UV2", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV2)
            .add("Normal", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_NORMAL)
            .add("AmSlot", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV1)
            .build();
    /** The slot format plus the section offset at location 8 (instanced, picked by the draw command's base instance). */
    private static final VertexFormat INST_FORMAT = ee.vance.antimatter.plain.Formats.builder()
            .add("Position", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_POSITION)
            .add("Color", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_COLOR)
            .add("UV0", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV0)
            .add("UV2", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV2)
            .add("Normal", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_NORMAL)
            .add("AmSlot", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV1)
            .add("AmUnused6", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV1)
            .add("AmUnused7", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_UV1)
            .add("AmSecOff", com.mojang.blaze3d.vertex.DefaultVertexFormat.ELEMENT_POSITION)
            .build();
    private static final String INST_DECL = "in vec3 AmSecOff;\n#define ChunkOffset AmSecOff\n";

    static final class Variant {
        final ShaderInstance shader;
        final ShaderInstance from;
        final int locBase;
        final int locOffsets;
        /** The source reads UV2 only through vanilla's clamped light map lookup and never reads Normal. */
        final boolean compactSafe;
        /** Checked once against the live 1.21.1 sources, including their expanded imports. */
        boolean vanillaSolid;
        boolean fixedPosition;
        /** A host's pack program patched for the fixed point base (its position math is the host's own, not vanilla's). */
        boolean hostPacked;
        boolean relativeOffsets;
        boolean stockPosition;
        boolean stockCutout;
        boolean stockTranslucent;
        boolean tileRepeat;
        /** Drawn with at least once (a driver that compiles at the first draw has done it). */
        boolean drawn;
        /** Uniforms copied from vanilla's program at every use (TerrainGl.mirrorPlan); empty on plain vanilla. */
        int[] mirror = new int[0];
        /** Per mirror entry, the value object vanilla's shader instance holds for it (null: read from vanilla's program). */
        com.mojang.blaze3d.shaders.Uniform[] mirrorFrom;
        /** The same shader reading the offset by draw index (gl_DrawID) instead of by slot, or null. */
        Variant drawId;
        /**
         * The same shader reading the offset from an instanced attribute (location 8) picked by the draw command's base
         * instance (GL 4.3 indirect path): one multi-draw per page for every region, or null.
         */
        Variant inst;
        /** With a shader pack: {@link #inst} without outputs, for the depth of an opaque layer ({@link PackDepth}), or null. */
        Variant bare;

        Variant(ShaderInstance shader, ShaderInstance from, int locBase, int locOffsets, boolean compactSafe) {
            this.shader = shader;
            this.from = from;
            this.locBase = locBase;
            this.locOffsets = locOffsets;
            this.compactSafe = compactSafe;
        }
    }

    private static Variant[] VARIANTS = new Variant[Terrain.LAYERS];
    /**
     * Per layer, variants made earlier for other shaders that may come back (a shader pack turned off and on again):
     * the layer swaps to one of them instead of compiling. At most {@link #KEEP} per layer, most recent first; one whose
     * shader was closed (a resource reload, the pack changed) is dropped at the next swap.
     */
    private static java.util.ArrayList<Variant>[] KEPT = kept(Terrain.LAYERS);
    private static final int KEEP = 4; // vanilla's, the pack's and those of two packs drawn before it
    /** Vanilla shader instance we last failed to patch per layer (do not retry every frame). */
    private static ShaderInstance[] FAILED = new ShaderInstance[Terrain.LAYERS];

    /** Layer count changed (mods add chunk layers): new tables. */
    static void resize(int n) {
        closeAll();
        VARIANTS = new Variant[n];
        KEPT = kept(n);
        FAILED = new ShaderInstance[n];
    }

    @SuppressWarnings("unchecked")
    private static java.util.ArrayList<Variant>[] kept(int n) {
        java.util.ArrayList<Variant>[] k = new java.util.ArrayList[n];
        for (int i = 0; i < n; i++) {
            k[i] = new java.util.ArrayList<>(KEEP + 1);
        }
        return k;
    }
    private static int generation;
    /** The variant being built starts from the compiled (already preprocessed) source of vanilla's program. */
    private static boolean buildingLive;

    private TerrainShaders() {
    }

    /** Variant for the shader vanilla just set up for this layer, or null (per-section path). Render thread. */
    static Variant get(int layer, ShaderInstance current) {
        if (current == null) {
            return null;
        }
        Variant v = VARIANTS[layer];
        if (v != null && v.from == current) {
            return v;
        }
        if (FAILED[layer] == current) {
            return null;
        }
        Variant back = swap(layer, current);
        if (back != null) {
            return back;
        }
        try {
            v = build(layer, current);
        } catch (Throwable t) {
            Log.warn("Terrain: no multi-draw shader for " + current.getName() + " (" + t + "), drawing it section by section");
            v = null;
        }
        if (v == null) {
            FAILED[layer] = current;
            return null;
        }
        VARIANTS[layer] = v;
        return v;
    }

    /** The variant being built is for a pack that is not drawn with yet. */
    private static boolean forPack;

    /**
     * Makes the variant of a pack's program for a layer before the pack is drawn with, and lays it where {@link #get} (or {@link #other}, {@code otherCamera}) looks
     * first. The layer goes on with the one it has. Nothing is remembered when it cannot be made: {@link #get} finds out for itself.
     */
    static void ahead(int layer, ShaderInstance shader, boolean otherCamera) {
        if (otherCamera) {
            other(layer, shader);
            return;
        }
        if (VARIANTS[layer] != null && VARIANTS[layer].from == shader || FAILED[layer] == shader) {
            return;
        }
        for (Variant k : KEPT[layer]) {
            if (k.from == shader) {
                return;
            }
        }
        Variant v;
        forPack = true;
        try {
            v = build(layer, shader);
        } catch (Throwable t) {
            v = null;
        } finally {
            forPack = false;
        }
        if (v != null) {
            KEPT[layer].add(0, v);
            while (KEPT[layer].size() > KEEP) {
                close(KEPT[layer].remove(KEPT[layer].size() - 1));
            }
        }
    }

    /** The variant built last for this layer, or null. */
    static Variant current(int layer) {
        return layer < VARIANTS.length ? VARIANTS[layer] : null;
    }

    /** A variant exists for this layer (built from whatever shader the layer used last). */
    static boolean has(int layer) {
        return VARIANTS[layer] != null;
    }

    /** Check each way this layer can be submitted before choosing smaller positions. */
    static boolean fixedSafe(int layer) {
        Variant v = current(layer);
        return v != null && (v.stockPosition || v.hostPacked) && v.fixedPosition
                && (v.inst == null || v.inst.fixedPosition)
                && (v.drawId == null || v.drawId.fixedPosition);
    }

    static boolean compactSafe(int layer) {
        Variant v = VARIANTS[layer];
        return v != null && v.compactSafe;
    }

    static void closeAll() {
        for (int l = 0; l < Terrain.LAYERS; l++) {
            close(VARIANTS[l]);
            VARIANTS[l] = null;
            for (Variant k : KEPT[l]) {
                close(k);
            }
            KEPT[l].clear();
            FAILED[l] = null;
        }
        releaseOthers();
    }

    /**
     * The layer's shader changed: the current variant is kept for later, and a kept one made for {@code current} (if
     * any) becomes current. Returns it, or null when {@code current} needs a new variant.
     */
    private static Variant swap(int layer, ShaderInstance current) {
        java.util.ArrayList<Variant> kept = KEPT[layer];
        Variant found = null;
        for (int i = kept.size() - 1; i >= 0; i--) {
            Variant k = kept.get(i);
            if (k.from == current && found == null) {
                found = kept.remove(i);
            } else if (closed(k.from)) {
                kept.remove(i);
                close(k);
            }
        }
        Variant v = VARIANTS[layer];
        VARIANTS[layer] = found;
        if (v != null) {
            if (closed(v.from)) {
                close(v);
            } else {
                kept.add(0, v);
                while (kept.size() > KEEP) {
                    close(kept.remove(kept.size() - 1));
                }
            }
        }
        return found; // nothing is logged: this is in the picture a key press waits for, five times
    }

    /**
     * The shader instance was closed (its vertex program is no longer the one registered under its name: the instance
     * was closed, or a reload replaced it): nothing will hand it to a layer again.
     */
    private static boolean closed(ShaderInstance s) {
        com.mojang.blaze3d.shaders.Program p = s.getVertexProgram();
        return p == null || com.mojang.blaze3d.shaders.Program.Type.VERTEX.getPrograms().get(p.getName()) != p;
    }

    private static void close(Variant v) {
        if (v != null) {
            try {
                v.shader.close();
                if (v.drawId != null) {
                    v.drawId.shader.close();
                }
                if (v.inst != null) {
                    v.inst.shader.close();
                }
                if (v.bare != null) {
                    v.bare.shader.close();
                }
            } catch (Throwable t) {
                Log.warn("Terrain: closing shader failed: " + t);
            }
        }
    }

    // ---- variants for another camera's pass (ShadowDraw): keyed by the host's shader, never touching the layer table

    private static final java.util.IdentityHashMap<ShaderInstance, Variant> OTHER = new java.util.IdentityHashMap<>();
    private static final java.util.Set<ShaderInstance> OTHER_FAILED = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /**
     * The plain slot variant (offset table by slot, no draw index or base instance copies) of a host shader used by
     * another camera's pass, or null when it cannot be made. Built once per shader; {@link #release} closes it.
     */
    static Variant other(int layer, ShaderInstance shader) {
        Variant v = OTHER.get(shader);
        if (v != null || OTHER_FAILED.contains(shader)) {
            return v;
        }
        try {
            v = build(layer, shader, false);
        } catch (Throwable t) {
            Log.warn("Terrain: no multi-draw shader for " + shader.getName() + " (" + t + ")");
            v = null;
        }
        if (v == null) {
            OTHER_FAILED.add(shader);
        } else {
            OTHER.put(shader, v);
        }
        return v;
    }

    /** The host closed this shader: its variant for another camera's pass goes too. */
    static void release(ShaderInstance shader) {
        OTHER_FAILED.remove(shader);
        Variant v = OTHER.remove(shader);
        if (v != null) {
            try {
                v.shader.close();
            } catch (Throwable t) {
                Log.warn("Terrain: closing shader failed: " + t);
            }
        }
    }

    static void releaseOthers() {
        for (ShaderInstance s : new java.util.ArrayList<>(OTHER.keySet())) {
            release(s);
        }
        OTHER_FAILED.clear();
    }

    private static boolean opaque(int layer) {
        RenderType t = Terrain.typeOf(layer);
        return t == RenderType.solid() || t == RenderType.cutoutMipped() || t == RenderType.cutout();
    }

    private static Variant build(int layer, ShaderInstance current) throws Exception {
        return build(layer, current, true);
    }

    private static Variant build(int layer, ShaderInstance current, boolean extras) throws Exception {
        boolean allowTiles = extras && layer == Terrain.solidIndex && Feature.TERRAIN_TILES.on() && !Terrain.extWanted() && !ShaderBridge.packActive() && !forPack;
        if (allowTiles) {
            try {
                Variant v = build(layer, current, true, true);
                if (v != null) return v;
            } catch (Exception badShader) {
                Guard.fail(Feature.TERRAIN_TILES, badShader);
            }
        }
        return build(layer, current, extras, false);
    }

    private static Variant build(int layer, ShaderInstance current, boolean extras, boolean allowTiles) throws Exception {
        ResourceManager rm = Minecraft.getInstance().getResourceManager();
        ResourceLocation id = ResourceLocation.parse(current.getName());
        ResourceLocation jsonLoc = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), "shaders/core/" + id.getPath() + ".json");
        String jsonText = read(rm, jsonLoc);
        JsonObject json = JsonParser.parseString(jsonText).getAsJsonObject();
        ResourceLocation vId = ResourceLocation.parse(json.get("vertex").getAsString());
        ResourceLocation fId = ResourceLocation.parse(json.get("fragment").getAsString());
        ResourceLocation vLoc = ResourceLocation.fromNamespaceAndPath(vId.getNamespace(), "shaders/core/" + vId.getPath() + ".vsh");
        ResourceLocation fLoc = ResourceLocation.fromNamespaceAndPath(fId.getNamespace(), "shaders/core/" + fId.getPath() + ".fsh");
        Resource vRes = ee.vance.antimatter.api.ShaderBridge.resource(rm, vLoc).orElseThrow(() -> new java.io.FileNotFoundException(vLoc.toString()));
        // The source the driver compiled for vanilla's program, after every preprocessor (vanilla's imports, and mods
        // such as Sable through Veil that change the chunk shaders at compile time). The variant is that source with
        // the offset lookup patched in, so it computes what vanilla's program computes; the files are the fallback.
        int[] attached = TerrainGl.programShaders(current.getId());
        String liveV = TerrainGl.shaderSource(attached[0]);
        String liveF = TerrainGl.shaderSource(attached[1]);
        boolean live = liveV != null && liveF != null;
        buildingLive = live;
        var stock = ee.vance.antimatter.plain.StockShaders.match(liveV, liveF, EarlyDepth::originalTerrainVertex);
        liveV = stock.vertex();
        liveF = stock.fragment();
        String vsh = live ? liveV : read(rm, vLoc);
        String fsh = live ? liveF : read(rm, fLoc);
        boolean original = live && extras && layer == Terrain.solidIndex && EarlyDepth.originalSolid(stock.vertexSignature(), stock.fragmentSignature());
        boolean tiled = allowTiles && original && TileMesh.canPatch(vsh, fsh);
        if (tiled) {
            vsh = TileMesh.vertex(vsh);
            fsh = TileMesh.fragment(fsh);
        }
        String tag = tiled ? "t" : "";
        Matcher m = DECL.matcher(vsh);
        if (!m.find()) {
            Log.info("Terrain: " + vLoc + " declares no plain ChunkOffset uniform, layer drawn section by section");
            return null;
        }
        int declStart = m.start();
        int declEnd = m.end();
        if (m.find()) {
            return null;
        }
        String patched = slotSource(vsh, declStart, declEnd, ee.vance.antimatter.core.Feature.TERRAIN_UBO.on());
        boolean compactSafe = compactSafe(vsh, rm, live);

        Variant base = instance(layer, current, json, vRes, rm, patched, fsh, SLOT_FORMAT, tag, compactSafe);
        if (base == null) {
            return null;
        }
        base.vanillaSolid = original && base.mirror.length == 0;
        base.stockPosition = base.vanillaSolid || live && extras && base.mirror.length == 0
                && EarlyDepth.originalTerrainVertex(stock.vertexSignature());
        // The standard translucent program shares the solid shader pair.
        // Its render state supplies blending and there is no alpha discard.
        base.stockTranslucent = base.stockPosition && !tiled
                && current == net.minecraft.client.renderer.GameRenderer.getRendertypeTranslucentShader()
                && EarlyDepth.originalSolid(stock.vertexSignature(), stock.fragmentSignature());
        base.tileRepeat = tiled && base.vanillaSolid;
        if (base.stockPosition && !original && !tiled) {
            // Only the standard alpha test distinguishes these fragments
            // from the stock solid program. Require the live source match.
            String threshold = current == net.minecraft.client.renderer.GameRenderer.getRendertypeCutoutMippedShader()
                    ? "0.5" : "0.1";
            String test = "    if (color.a < " + threshold + ") {\n        discard;\n    }\n";
            String fragment = stock.fragmentSignature();
            int at = fragment.indexOf(test);
            base.stockCutout = at >= 0 && EarlyDepth.originalSolid(stock.vertexSignature(), fragment.substring(0, at) + fragment.substring(at + test.length()));
        }
        // draw index offsets: the same source with the offset taken from a per-call block by gl_DrawID
        String byDraw = null;
        if (extras && ee.vance.antimatter.core.Feature.TERRAIN_DRAWID.on() && TerrainGl.drawParameters()) {
            byDraw = drawIdSource(vsh, declStart, declEnd);
            if (byDraw != null) {
                base.drawId = instanceByDraw(layer, current, json, vRes, rm, byDraw, fsh, SLOT_FORMAT, tag + "d", compactSafe);
            }
        }
        // offsets by base instance (GL 4.3 indirect path): the same source with the offset from an instanced attribute
        boolean inst = extras && TerrainGl.indirectAndStorage();
        // both programs of a layer that settles its depth first have to put every corner in exactly the same place
        boolean twice = extras && opaque(layer) && PackDepth.wanted(current, forPack);
        String instSrc = instSource(vsh, declStart, declEnd, twice);
        if (inst) {
            boolean relative = base.stockPosition && base.fixedPosition && current.CHUNK_OFFSET != null;
            if (relative) {
                instSrc = vsh.substring(0, declEnd) + "\nin vec3 AmSecOff;\n"
                        + vsh.substring(declEnd).replace("ChunkOffset", "(AmSecOff + ChunkOffset)");
            }
            base.inst = instanceInst(layer, current, json, vRes, rm, instSrc, fsh, INST_FORMAT, tag + "i", compactSafe);
            if (relative && base.inst != null) {
                if (base.inst.shader.CHUNK_OFFSET == null) {
                    base.inst.shader.close();
                    base.inst = null;
                } else base.inst.relativeOffsets = true;
            }
        }
        String silent = twice && base.inst != null ? PackDepth.withoutOutputs(fsh) : null;
        if (silent != null) base.bare = instanceInst(layer, current, json, vRes, rm, instSrc, silent, INST_FORMAT, tag + "z", compactSafe);
        if (base.bare != null && base.bare.fixedPosition != base.inst.fixedPosition) {
            base.bare.shader.close();
            base.bare = null;
        }
        if (base.bare != null) PackDepth.forget(); // another pack: both ways are measured anew
        if (base.drawId != null) {
            Log.info("Terrain: " + current.getName() + " also reads offsets by draw index (gl_DrawID)");
        }
        if (base.inst != null) {
            Log.info("Terrain: " + current.getName() + " also reads offsets by base instance (one multi-draw per page on the indirect path)");
        }
        Log.info("Terrain: multi-draw shader for " + current.getName() + " ready (" + vRes.sourcePackId() + (live ? ", compiled source" : ", files") + ")"
                + (compactSafe ? ", compact vertices allowed" : ", compact vertices not allowed"));
        return base;
    }

    private static Variant instance(int layer, ShaderInstance current, JsonObject json, Resource vRes, ResourceManager rm,
                                    String vsh, String fsh, VertexFormat format, String tag, boolean compactSafe) throws Exception {
        int gen = ++generation;
        String name = "terrain/l" + layer + tag + "_g" + gen;
        ResourceLocation myId = ResourceLocation.fromNamespaceAndPath("antimatter", name);
        JsonObject myJson = json.deepCopy();
        myJson.addProperty("vertex", myId.toString());
        myJson.addProperty("fragment", myId.toString());
        JsonArray uniforms = myJson.getAsJsonArray("uniforms");
        if (uniforms != null && !(format == INST_FORMAT && DECL.matcher(vsh).find())) {
            JsonArray kept = new JsonArray();
            for (JsonElement e : uniforms) {
                if (!(e.isJsonObject() && "ChunkOffset".equals(e.getAsJsonObject().get("name").getAsString()))) {
                    kept.add(e);
                }
            }
            myJson.add("uniforms", kept);
        }
        ResourceLocation myJsonLoc = ResourceLocation.fromNamespaceAndPath("antimatter", "shaders/core/" + name + ".json");
        ResourceLocation myVLoc = ResourceLocation.fromNamespaceAndPath("antimatter", "shaders/core/" + name + ".vsh");
        ResourceLocation myFLoc = ResourceLocation.fromNamespaceAndPath("antimatter", "shaders/core/" + name + ".fsh");
        // a host's pack program reads UV2 and Normal from the pack stream while it draws: it takes the fixed point base
        // when the host decodes compact pack vertices (Terrain.packCompactHost)
        boolean hostProgram = current instanceof ShaderBridge.HostShader && Terrain.packCompactHost();
        boolean fixed = fixed(vsh, compactSafe, hostProgram);
        // A missing fourth attribute component is 1. The old float layout can
        // therefore reuse these programs on restarts without any uniform updates.
        String vertexSource = fixed ? CompactVertex.fixedSource(vsh) : vsh;
        String myJsonText = myJson.toString();
        ResourceProvider provider = loc -> {
            if (loc.equals(myJsonLoc)) {
                return Optional.of(text(vRes, myJsonText));
            }
            if (loc.equals(myVLoc)) {
                return Optional.of(text(vRes, vertexSource));
            }
            if (loc.equals(myFLoc)) {
                return Optional.of(text(vRes, fsh));
            }
            return ee.vance.antimatter.api.ShaderBridge.resource(rm, loc);
        };
        // A live source is final GLSL: every preprocessor already ran on it. Compiled as is, so a mod that patches
        // sources in the preprocessor (Polytone's colored light include) does not patch the same text a second time.
        String rawName = buildingLive ? myId.toString() : null;
        if (rawName != null) {
            RawShaderSource.begin(rawName);
        }
        ShaderInstance shader;
        try {
            shader = new ShaderInstance(provider, myId, format);
        } finally {
            if (rawName != null) {
                RawShaderSource.end(rawName);
            }
        }
        ee.vance.antimatter.probe.CompileWindow.programsMade();
        int program = shader.getId();
        int slotLoc = TerrainGl.attribLocation(program, "AmSlot");
        int locBase = TerrainGl.uniformLocation(program, "AmBase");
        int locOffsets = TerrainGl.uniformLocation(program, "AmOffsets");
        if (TerrainGl.attribLocation(program, "AmSecOff") == 8) {
            slotLoc = 5; // no slot attribute: the offset comes by base instance
            locBase = -4;
            locOffsets = -4;
        } else if (TerrainGl.hasBlock(program, "AmDrawBlock")) {
            TerrainGl.blockBinding(program, "AmDrawBlock", DRAW_BINDING);
            slotLoc = 5; // no slot attribute: the offset comes by draw index
            locBase = -3;
            locOffsets = -3;
        } else if (TerrainGl.hasBlock(program, "AmOffsetBlock")) {
            TerrainGl.blockBinding(program, "AmOffsetBlock", OFFSET_BINDING);
            locBase = -2; // uniform block mode: no base uniform, no sampler
            locOffsets = -2;
        }
        if (slotLoc != 5 || locBase == -1 || locOffsets == -1) {
            shader.close();
            Log.warn("Terrain: multi-draw shader " + name + " for " + current.getName() + " has slot " + slotLoc + ", base " + locBase
                    + ", offsets " + locOffsets + "; not used");
            return null;
        }
        // uniforms the shader instance does not set itself (a mod added them to vanilla's shader): copied from
        // vanilla's program at every use
        java.util.Set<String> managed = new java.util.HashSet<>(java.util.List.of("AmBase", "AmOffsets", "AmOff"));
        for (String key : new String[]{"uniforms", "samplers"}) {
            JsonArray arr = myJson.getAsJsonArray(key);
            if (arr != null) {
                for (JsonElement e : arr) {
                    if (e.isJsonObject() && e.getAsJsonObject().has("name")) {
                        managed.add(e.getAsJsonObject().get("name").getAsString());
                    }
                }
            }
        }
        ee.vance.antimatter.api.ShaderBridge.Host host = ee.vance.antimatter.api.ShaderBridge.host();
        if (host != null) {
            // uniforms the shader host uploads itself at every use (Terrain.use): never read back from its program
            for (String u : TerrainGl.activeUniformNames(program)) {
                if (host.ownsUniform(current, u)) {
                    managed.add(u);
                }
            }
        }
        java.util.List<String> names = new java.util.ArrayList<>();
        int[] mirror = TerrainGl.mirrorPlan(current.getId(), program, managed, names);
        if (mirror == null) {
            shader.close();
            Log.warn("Terrain: multi-draw shader " + name + " for " + current.getName() + " reads a uniform vanilla's program lacks; not used");
            return null;
        }
        if (mirror.length > 0) {
            Log.info("Terrain: " + current.getName() + " has " + mirror.length / 4 + " uniform values set by other mods, mirrored from vanilla's program");
        }
        Variant v = new Variant(shader, current, locBase, locOffsets, compactSafe);
        v.fixedPosition = fixed;
        v.hostPacked = fixed && hostProgram;
        v.mirror = mirror;
        v.mirrorFrom = mirrorSources(current, mirror, names);
        return v;
    }

    /** The vertex source with {@code uniform vec3 ChunkOffset;} replaced by a lookup by the vertex's slot. */
    private static String slotSource(String vsh, int declStart, int declEnd, boolean ubo) {
        return vsh.substring(0, declStart)
                + (ubo ? "layout(std140) uniform AmOffsetBlock { vec4 AmOff[256]; };\nin int AmSlot;\n"
                + "#define ChunkOffset (AmOff[AmSlot].xyz)\n"
                : "uniform samplerBuffer AmOffsets;\nuniform int AmBase;\nin int AmSlot;\n"
                + "#define ChunkOffset (texelFetch(AmOffsets, AmBase + AmSlot).xyz)\n")
                + vsh.substring(declEnd);
    }

    /** The same by the draw command's base instance. */
    private static String instSource(String vsh, int declStart, int declEnd, boolean twice) {
        return vsh.substring(0, declStart) + INST_DECL + (twice ? PackDepth.INVARIANT : "") + vsh.substring(declEnd);
    }

    /** The program reads positions with the fixed point base. */
    private static boolean fixed(String vsh, boolean compactSafe, boolean hostProgram) {
        return (compactSafe || hostProgram) && (ShaderBridge.host() == null || Terrain.packCompactHost())
                && Feature.TERRAIN_COMPACT.on() && CompactVertex.fixedDecodable(vsh, hostProgram);
    }

    /** What the driver gets for one copy of a layer's program. */
    record Copy(String vsh, String fsh, List<String> attributes) {
    }

    /**
     * The copies {@link #build} will make of a shader host's program with these sources (as the driver has them), word for word: they can be
     * started before the program itself is there ({@code ProgramCache.startAhead}). Empty when it would make none. One that were different here
     * would only be compiled twice, never drawn wrongly: the real copy is always looked up by its own text.
     *
     * @param plain       another camera's pass: offsets by slot only
     * @param byInstance  the indirect path is there
     * @param onlyOutputs an opaque layer whose depth may be settled first ({@link PackDepth#wanted})
     */
    static List<Copy> copies(String vsh, String fsh, boolean plain, boolean byInstance, boolean onlyOutputs, boolean ubo, java.util.function.UnaryOperator<String> positions) {
        Matcher m = DECL.matcher(vsh);
        if (!m.find()) return List.of();
        int from = m.start(), to = m.end();
        if (m.find()) return List.of();
        List<Copy> out = new java.util.ArrayList<>();
        out.add(new Copy(positions.apply(slotSource(vsh, from, to, ubo)), fsh, SLOT_FORMAT.getElementAttributeNames()));
        if (plain || !byInstance) return out;
        String inst = positions.apply(instSource(vsh, from, to, onlyOutputs));
        out.add(new Copy(inst, fsh, INST_FORMAT.getElementAttributeNames()));
        String silent = onlyOutputs ? PackDepth.withoutOutputs(fsh) : null;
        if (silent != null) out.add(new Copy(inst, silent, INST_FORMAT.getElementAttributeNames()));
        return out;
    }

    /** Starts them. {@code gsh}: the program's geometry stage or null. False when the driver keeps no binaries. Render thread. */
    static boolean start(String vsh, String gsh, String fsh, boolean plain, boolean onlyOutputs) {
        boolean host = Terrain.packCompactHost(), compact = compactSafe(vsh, null, true);
        for (Copy c : copies(vsh, fsh, plain, TerrainGl.indirectAndStorage(), onlyOutputs && Feature.PACK_DEPTH.on(), Feature.TERRAIN_UBO.on(),
                v -> fixed(v, compact, host) ? CompactVertex.fixedSource(v) : v)) {
            if (!ee.vance.antimatter.gpu.gl.ProgramCache.startAhead(c.vsh, gsh, c.fsh, c.attributes)) return false;
        }
        return true;
    }

    /**
     * The vertex source with {@code uniform vec3 ChunkOffset;} replaced by a lookup by draw index. The extension line has
     * to come right after {@code #version} (before any other token).
     */
    private static String drawIdSource(String vsh, int declStart, int declEnd) {
        Matcher v = VERSION.matcher(vsh);
        if (!v.find() || v.end() > declStart) {
            return null;
        }
        return vsh.substring(0, v.end()) + "\n#extension GL_ARB_shader_draw_parameters : require\n"
                + vsh.substring(v.end(), declStart)
                + "layout(std140) uniform AmDrawBlock { vec4 AmDrawOff[" + DRAW_ENTRIES + "]; };\n"
                + "#define ChunkOffset (AmDrawOff[gl_DrawIDARB].xyz)\n"
                + vsh.substring(declEnd);
    }

    private static final Pattern VERSION = Pattern.compile("#version[^\\n]*");

    /** A base-instance variant (offset from the instanced attribute AmSecOff). Null if it does not link. */
    private static Variant instanceInst(int layer, ShaderInstance current, JsonObject json, Resource vRes, ResourceManager rm,
                                        String vsh, String fsh, VertexFormat format, String tag, boolean compactSafe) {
        try {
            return instance(layer, current, json, vRes, rm, vsh, fsh, format, tag, compactSafe);
        } catch (Throwable t) {
            Log.warn("Terrain: no base instance shader for " + current.getName() + " (" + t + "), offsets by slot");
            return null;
        }
    }

    /** A draw-index variant: no slot attribute or offset table, the block bound per call. Null if it does not link. */
    private static Variant instanceByDraw(int layer, ShaderInstance current, JsonObject json, Resource vRes, ResourceManager rm,
                                          String vsh, String fsh, VertexFormat format, String tag, boolean compactSafe) {
        try {
            Variant v = instance(layer, current, json, vRes, rm, vsh, fsh, format, tag, compactSafe);
            return v;
        } catch (Throwable t) {
            Log.warn("Terrain: no draw index shader for " + current.getName() + " (" + t + "), offsets by slot");
            return null;
        }
    }

    /**
     * Compact vertices drop Normal and store light in [0, 255]: exact only if the shader never reads Normal and reads
     * UV2 only through minecraft_sample_lightmap, whose clamp maps every value above 248 and below 8 the same way.
     */
    /**
     * A pack can replace GameRenderer's layer getters before the first upload. Its side stream
     * supplies UV2 and Normal while active, but a fast toggle drops those attributes immediately.
     * Consult the regular shader map once at startup, including any mod's edits to the live source.
     */
    static boolean compactWithoutPack() {
        Minecraft mc = Minecraft.getInstance();
        for (String name : new String[]{"rendertype_solid", "rendertype_cutout_mipped", "rendertype_cutout",
                "rendertype_translucent", "rendertype_tripwire"}) {
            ShaderInstance shader = mc.gameRenderer.getShader(name);
            if (shader == null || shader.getId() <= 0) return false;
            int[] parts = TerrainGl.programShaders(shader.getId());
            String source = ee.vance.antimatter.plain.StockShaders.match(TerrainGl.shaderSource(parts[0]), TerrainGl.shaderSource(parts[1]), EarlyDepth::originalTerrainVertex).vertex();
            if (source == null || !compactSafe(source, mc.getResourceManager(), true)) return false;
        }
        return true;
    }

    private static boolean compactSafe(String vsh, ResourceManager rm, boolean live) {
        String body = vsh.replaceAll("in\\s+vec3\\s+Normal\\s*;", "").replaceAll("in\\s+ivec2\\s+UV2\\s*;", "");
        if (body.contains("Normal")) {
            return false;
        }
        String uses = body.replace("minecraft_sample_lightmap(Sampler2, UV2)", "");
        if (uses.contains("UV2")) {
            return false;
        }
        if (live) {
            return vsh.contains(LIGHT_CLAMP); // imports are already inlined
        }
        try {
            String light = read(rm, ResourceLocation.withDefaultNamespace("shaders/include/light.glsl"));
            return light.contains(LIGHT_CLAMP);
        } catch (Exception e) {
            return false;
        }
    }

    private static Resource text(Resource like, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        return new Resource(like.source(), () -> (InputStream) new ByteArrayInputStream(bytes));
    }

    /** A shader resource: the shader host's (Antimatter Shaders) first, then the resource manager's. */
    private static String read(ResourceManager rm, ResourceLocation loc) throws Exception {
        Resource r = ee.vance.antimatter.api.ShaderBridge.resource(rm, loc).orElseThrow(() -> new java.io.FileNotFoundException(loc.toString()));
        try (InputStream in = r.open()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    /**
     * The value objects behind mirrored uniforms: vanilla's shader instance's own Uniform for that name when its type
     * and size match the program's. Those are what vanilla's apply() uploads; the rest stay on the read-back path.
     */
    private static com.mojang.blaze3d.shaders.Uniform[] mirrorSources(ShaderInstance current, int[] plan, java.util.List<String> names) {
        if (plan.length == 0 || names.size() != plan.length / 4) {
            return null;
        }
        com.mojang.blaze3d.shaders.Uniform[] from = new com.mojang.blaze3d.shaders.Uniform[plan.length / 4];
        int found = 0;
        for (int e = 0; e < from.length; e++) {
            String name = names.get(e);
            if (name.endsWith("]")) {
                continue; // array elements: read back
            }
            com.mojang.blaze3d.shaders.Uniform u;
            try {
                u = current.getUniform(name);
            } catch (Throwable t) {
                u = null;
            }
            if (u == null) {
                continue;
            }
            int kind = plan[e * 4];
            int cols = plan[e * 4 + 3];
            int type = u.getType();
            boolean fits = kind == 0 ? type == 3 + cols && u.getCount() == cols
                    : kind == 1 ? type == cols - 1 && u.getCount() == cols
                    : type == 6 + cols && u.getCount() == cols * cols;
            if (fits) {
                from[e] = u;
                found++;
            }
        }
        Log.info("Terrain: " + current.getName() + ": " + found + " of " + from.length + " mirrored uniforms come from vanilla's uniform objects, "
                + (from.length - found) + " are read back");
        return found == 0 ? null : from;
    }

    static String describe() {
        StringBuilder sb = new StringBuilder();
        for (int l = 0; l < Terrain.LAYERS; l++) {
            sb.append(VARIANTS[l] != null ? "M" : FAILED[l] != null ? "s" : "-");
        }
        return sb.toString();
    }
}
