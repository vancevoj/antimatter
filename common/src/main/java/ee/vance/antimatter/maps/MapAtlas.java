package ee.vance.antimatter.maps;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;

/**
 * Map atlas: every map (128x128, vanilla {@code MapRenderer.MapInstance}) gets a layer in a shared array texture, and
 * the map quad is drawn with a copy of vanilla's text shader that samples that layer. A wall of maps is then one draw
 * per page instead of one texture bind and one draw per map.
 *
 * <p>Exact by construction: the layer holds the map's own pixels byte for byte (read back and compared once per
 * session), filtered like vanilla's map texture (nearest, no mipmaps, repeat); the quad keeps the map's own UVs, so the
 * same texel is picked for every fragment; the vertex color the map quad always carries (white) is replaced by the
 * constant white in the shader, and its bytes carry the layer instead. Render state is vanilla's text render type
 * (translucent blend, lightmap, sorted on upload); map pixels are opaque or fully transparent (discarded), so merging
 * quads of several maps into one sorted draw cannot change a blend.
 */
public final class MapAtlas {
    static final int CELL = 128;
    private static final int MAX_PAGES = 16;
    private static final List<Page> PAGES = new ArrayList<>();
    /** 0 unproven, 1 proven by readback, -1 failed. */
    private static int state;
    /** The array shader, set when NeoForge registers shaders; null: maps draw from their own textures. */
    static ShaderInstance shader;
    private static ByteBuffer scratch;

    public static long atlasQuads;
    public static long ownQuads;
    public static long uploads;
    public static long lateUploads;
    public static long lateTextures;

    private MapAtlas() {
    }

    /** One page: a GL_TEXTURE_2D_ARRAY of 128x128 layers, with its own render type. */
    public static final class Page {
        final int index;
        final int layers;
        final int id;
        final BitSet used;
        final RenderType type;

        Page(int index, int layers) {
            this.index = index;
            this.layers = layers;
            this.used = new BitSet(layers);
            this.id = TextureUtil.generateTextureId();
            int prevActive = GlStateManager._getActiveTexture();
            GlStateManager._activeTexture(GL13.GL_TEXTURE0);
            GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, id);
            // vanilla's map texture: nearest, no mipmaps (TextureUtil.prepareImage), repeat (never set to clamp)
            GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_NEAREST);
            GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_S, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL11.GL_TEXTURE_WRAP_T, GL11.GL_REPEAT);
            GL11.glTexParameteri(GL30.GL_TEXTURE_2D_ARRAY, GL12.GL_TEXTURE_MAX_LEVEL, 0);
            GL11.glTexParameterf(GL30.GL_TEXTURE_2D_ARRAY, GL12.GL_TEXTURE_MIN_LOD, 0f);
            GL11.glTexParameterf(GL30.GL_TEXTURE_2D_ARRAY, GL12.GL_TEXTURE_MAX_LOD, 0f);
            GL11.glTexParameterf(GL30.GL_TEXTURE_2D_ARRAY, GL30.GL_TEXTURE_LOD_BIAS, 0f);
            GL12.glTexImage3D(GL30.GL_TEXTURE_2D_ARRAY, 0, GL11.GL_RGBA8, CELL, CELL, layers, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (ByteBuffer) null);
            GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0);
            GlStateManager._activeTexture(prevActive);
            int pageId = id;
            RenderStateShard.EmptyTextureStateShard texture = new RenderStateShard.EmptyTextureStateShard(() -> {
                // vanilla's sampler binding then binds texture 0 to unit 0's 2D target; the array target keeps this page
                RenderSystem.setShaderTexture(0, 0);
                int active = GlStateManager._getActiveTexture();
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, pageId);
                GlStateManager._activeTexture(active);
            }, () -> {
                int active = GlStateManager._getActiveTexture();
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0);
                GlStateManager._activeTexture(active);
            });
            // vanilla's RenderType.text with the array shader and texture
            this.type = RenderType.create("antimatter_map_atlas_" + index, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP, VertexFormat.Mode.QUADS,
                    786432, false, true, RenderType.CompositeState.builder()
                            .setShaderState(new RenderStateShard.ShaderStateShard(() -> shader))
                            .setTextureState(texture)
                            .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                            .setLightmapState(RenderStateShard.LIGHTMAP)
                            .createCompositeState(false));
        }
    }

    /** A map's layer. The quad's color bytes carry {@link #color()}. */
    public record Slot(Page page, int layer) {
        public RenderType type() {
            return page.type;
        }

        /** ARGB: layer low byte in red, high byte in green, alpha opaque. */
        public int color() {
            return 0xFF000000 | (layer & 0xFF) << 16 | (layer >> 8 & 0xFF) << 8;
        }
    }

    /** Mod bus: the array shader (vanilla's text shader with an array sampler), only while the feature is on. */
    public static void init(net.neoforged.bus.api.IEventBus modBus) {
        if (!Feature.MAP_ATLAS.on()) {
            return;
        }
        modBus.addListener(net.neoforged.neoforge.client.event.RegisterShadersEvent.class, e -> {
            try {
                e.registerShader(new ShaderInstance(e.getResourceProvider(), net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("antimatter", "map_array"),
                        DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP), s -> shader = s);
            } catch (Throwable t) {
                Guard.fail(Feature.MAP_ATLAS, t);
            }
        });
    }

    public static boolean ready() {
        return state >= 0 && shader != null;
    }

    /** A free layer, or null (pages full or GL too small): the map then draws from its own texture. */
    public static Slot allocate() {
        if (!ready()) {
            return null;
        }
        for (Page p : PAGES) {
            Slot s = take(p);
            if (s != null) {
                return s;
            }
        }
        if (PAGES.size() >= MAX_PAGES) {
            return null;
        }
        int max = GL11.glGetInteger(GL30.GL_MAX_ARRAY_TEXTURE_LAYERS);
        // the first page holds 32 maps (2 MB), later pages 256 (16 MB)
        int layers = Math.min(PAGES.isEmpty() ? 32 : 256, Math.min(max, 65536));
        if (layers < 2) {
            return null;
        }
        Page p = new Page(PAGES.size(), layers);
        PAGES.add(p);
        return take(p);
    }

    private static Slot take(Page p) {
        int layer = p.used.nextClearBit(0);
        if (layer >= p.layers) {
            return null;
        }
        p.used.set(layer);
        return new Slot(p, layer);
    }

    public static void free(Slot s) {
        if (s != null) {
            s.page.used.clear(s.layer);
        }
    }

    /** Copies the map's pixels into its layer, byte for byte. False: use the map's own texture. */
    public static boolean upload(Slot s, NativeImage pixels) {
        if (pixels == null || pixels.getWidth() != CELL || pixels.getHeight() != CELL || pixels.format() != NativeImage.Format.RGBA) {
            return false;
        }
        if (scratch == null) {
            scratch = MemoryUtil.memAlloc(CELL * CELL * 4);
        }
        ByteBuffer b = scratch;
        for (int y = 0; y < CELL; y++) {
            for (int x = 0; x < CELL; x++) {
                // NativeImage keeps RGBA bytes; getPixelRGBA reads them as a little endian int, so putting it back
                // little endian restores the same bytes
                b.putInt((x + y * CELL) * 4, pixels.getPixelRGBA(x, y));
            }
        }
        int prevActive = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, s.page.id);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ROW_LENGTH, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_PIXELS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_SKIP_ROWS, 0);
        GlStateManager._pixelStore(GL11.GL_UNPACK_ALIGNMENT, 4);
        GL12.glTexSubImage3D(GL30.GL_TEXTURE_2D_ARRAY, 0, 0, 0, s.layer, CELL, CELL, 1, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, b);
        if (state == 0) {
            prove(s);
        }
        GL11.glBindTexture(GL30.GL_TEXTURE_2D_ARRAY, 0);
        GlStateManager._activeTexture(prevActive);
        uploads++;
        return state > 0;
    }

    /** Reads the page back once per session and compares the layer with the bytes sent, byte for byte. */
    private static void prove(Slot s) {
        int bytes = CELL * CELL * 4;
        ByteBuffer back = MemoryUtil.memAlloc(bytes * s.page.layers);
        try {
            GlStateManager._pixelStore(GL11.GL_PACK_ROW_LENGTH, 0);
            GlStateManager._pixelStore(GL11.GL_PACK_SKIP_PIXELS, 0);
            GlStateManager._pixelStore(GL11.GL_PACK_SKIP_ROWS, 0);
            GlStateManager._pixelStore(GL11.GL_PACK_ALIGNMENT, 4);
            GL11.glGetTexImage(GL30.GL_TEXTURE_2D_ARRAY, 0, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, back);
            int bad = 0;
            int base = s.layer * bytes;
            for (int i = 0; i < bytes; i++) {
                if (back.get(base + i) != scratch.get(i)) {
                    bad++;
                }
            }
            if (bad == 0) {
                state = 1;
                Log.info("Map atlas: layer read back and matched the map byte for byte (" + s.page.layers + " layer page)");
            } else {
                state = -1;
                Guard.disable(Feature.MAP_ATLAS, "map atlas readback differed in " + bad + " bytes");
            }
        } finally {
            MemoryUtil.memFree(back);
        }
    }

    public static String stats() {
        int maps = 0;
        for (Page p : PAGES) {
            maps += p.used.cardinality();
        }
        return String.format(Locale.ROOT, "map atlas %s: %d maps in %d pages, %d quads from the atlas, %d from own textures, %d layer uploads, %d own textures made on use, %d late own uploads",
                state > 0 ? "on" : state < 0 || shader == null ? "off" : "unproven", maps, PAGES.size(), atlasQuads, ownQuads, uploads, lateTextures, lateUploads);
    }
}
