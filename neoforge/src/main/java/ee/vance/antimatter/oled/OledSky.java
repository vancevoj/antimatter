package ee.vance.antimatter.oled;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.oledthings.FrustumSkyAccess;
import ee.vance.antimatter.mixin.oledthings.LevelRendererSkyAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.culling.Frustum;

/**
 * OLED sky ({@code oled.sky}): the sky, the clouds and rain or snow do no work while no sight line can reach them.
 *
 * <p>Order of a frame: vanilla draws the sky before it updates its section graph and uploads new meshes, so the
 * proof for this frame does not exist yet at that point. When the last proof said "hidden", the sky call (and
 * NeoForge's AFTER_SKY stage right after it) is held and decided right after {@code compileSections}, before the
 * first terrain layer, on this frame's graph and meshes: drawn there if a line can reach it (with the sky's own fog
 * state put back around it), or left out. When the last proof said "visible", the sky is drawn where vanilla draws
 * it. Nothing draws between those two points, so the frame is the same either way. Clouds and weather come after
 * the terrain and use this frame's proof directly. Rain and snow columns are also tested one by one: a column
 * whose box is outside the view, or (while the camera is sealed) in no section a line can reach, is skipped; each
 * column has its own random seed, so the others draw the same.
 */
public final class OledSky {
    private static final SkyReach REACH = new SkyReach();
    private static boolean checked;
    private static boolean usable;
    /** Per part: another mod replaces that draw, so it is always called (the other parts still skip). */
    private static boolean skyOk;
    private static boolean cloudsOk;
    private static boolean rainOk;

    // this frame
    private static Frustum frustum;
    private static boolean capturedFrustum;
    private static boolean deferred;
    private static boolean lastHidden;
    private static Operation<Void> skyOp;
    private static Object[] skyArgs;
    private static Operation<Void> stageOp;
    private static Object[] stageArgs;
    private static float skyFogStart;
    private static float skyFogEnd;
    private static FogShape skyFogShape;
    private static final float[] skyFogColor = new float[4];
    private static boolean decided;

    // weather pass
    private static double rainCamY;
    private static int rainR;
    private static boolean rainActive;

    // stats
    private static long frames;
    private static long skySkipped;
    private static long skyLate;
    private static long cloudsSkipped;
    private static long cloudFrames;
    private static long rainColumns;
    private static long rainSkipped;
    private static long searches;
    private static long searchNs;

    private static boolean testQuads;
    private static long hiddenQuads;
    private static final org.joml.Matrix4f skyClip = new org.joml.Matrix4f();

    /** Keep all sky setup and callbacks. Reject only the finished sun or moon quad. */
    public static boolean outside(MeshData mesh) {
        var draw = mesh.drawState();
        if (draw.format() != DefaultVertexFormat.POSITION_TEX || draw.mode() != VertexFormat.Mode.QUADS
                || draw.vertexCount() != 4 || !ready() || !testQuads
                || ee.vance.antimatter.api.ShaderBridge.packActive()
                || RenderSystem.getShader() != GameRenderer.getPositionTexShader()
                || !ee.vance.antimatter.hud.Vignette.stockPositionTexture()) return false;
        skyClip.set(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix());
        if (!SkyQuad.outside(skyClip, mesh.vertexBuffer(), draw.format().getVertexSize())) return false;
        hiddenQuads++;
        if (hiddenQuads == 1) Log.info("Sky: offscreen celestial quad skipped");
        return true;
    }

    private OledSky() {
    }

    private static boolean baseChecked;
    private static boolean baseUsable;

    /** The sky part may act: on, and no other mod patches the draws it leaves out. */
    private static boolean ready() {
        return Feature.OLED_SKY.on() && prepared();
    }

    private static boolean prepared() {
        if (!Feature.OLED_SKY.canTurnOnNow() || !base()) {
            return false;
        }
        if (!checked) {
            checked = true;
            // A skipped sky or cloud call skips every other mod's injection inside it with it: fine for code that only
            // changes how that draw looks (it cannot be seen either), not for code that replaces the draw (it may keep
            // its own per-frame state). Rain is never skipped as a call, only its invisible columns through the
            // height lookup, so only a replaced method or another redirect of that lookup conflicts there.
            String lr = "net/minecraft/client/renderer/LevelRenderer";
            String sky = replacing(ForeignPatches.hits(lr, java.util.Set.of("renderSky")));
            String clouds = replacing(ForeignPatches.hits(lr, java.util.Set.of("renderClouds")));
            java.util.List<ForeignPatches.Hit> rain = new java.util.ArrayList<>();
            for (ForeignPatches.Hit h : ForeignPatches.hits(lr, java.util.Set.of("renderSnowAndRain"))) {
                if (h.kind().equals("Overwrite") || h.kind().equals("merged") || h.kind().equals("unreadable")
                        || h.kind().equals("Redirect") && h.target().contains("getHeight")) {
                    rain.add(h);
                }
            }
            skyOk = sky == null;
            testQuads = skyOk && ForeignPatches.touching(lr, "renderSky") == null
                    && ForeignPatches.touching("com/mojang/blaze3d/vertex/BufferUploader", "drawWithShader") == null;
            cloudsOk = clouds == null;
            rainOk = rain.isEmpty();
            if (!skyOk && !cloudsOk && !rainOk) {
                Guard.disable(Feature.OLED_SKY, "other mods replace the sky, cloud and weather draws: " + sky + " " + clouds + " " + ForeignPatches.text(rain));
                return false;
            }
            usable = true;
            Log.info("OLED sky: on" + (skyOk ? "" : "; sky always drawn (" + sky + ")") + (cloudsOk ? "" : "; clouds always drawn (" + clouds + ")")
                    + (rainOk ? "" : "; rain columns always drawn (" + ForeignPatches.text(rain) + ")"));
        }
        return usable;
    }

    /** The handlers that replace the method's body (a cancellable head injection or an overwrite), or null. */
    private static String replacing(java.util.List<ForeignPatches.Hit> hits) {
        java.util.List<ForeignPatches.Hit> r = new java.util.ArrayList<>();
        for (ForeignPatches.Hit h : hits) {
            if (h.replacesBody()) {
                r.add(h);
            }
        }
        return ForeignPatches.text(r);
    }

    /** The flood fill can run (its reflective handles resolved). */
    private static boolean base() {
        if (!baseChecked) {
            baseChecked = true;
            try {
                SkyReach.init();
                baseUsable = true;
            } catch (Throwable t) {
                Log.warn("OLED: the sealed proof is unavailable: " + t);
                Guard.fail(Feature.OLED_SKY, t);
            }
        }
        return baseUsable;
    }

    /** Some OLED part reads the fill this frame. */
    private static boolean fillWanted() {
        return base() && (ready() || Feature.OLED_PARTICLES.on() || Feature.OLED_ENTITIES.on());
    }

    /** renderLevel: vanilla's setupRender call, with the frustum this pass culls against. */
    public static void frustum(Frustum f, boolean captured) {
        frustum = f;
        capturedFrustum = captured;
    }

    /** The sky call in renderLevel. */
    public static void sky(Operation<Void> op, Object[] args) {
        decided = false;
        deferred = false;
        var lvl = Minecraft.getInstance().level;
        if (ready() && skyOk && lastHidden && lvl != null && vanillaEffects(lvl)) {
            deferred = true;
            skyOp = op;
            skyArgs = args;
            skyFogStart = RenderSystem.getShaderFogStart();
            skyFogEnd = RenderSystem.getShaderFogEnd();
            skyFogShape = RenderSystem.getShaderFogShape();
            System.arraycopy(RenderSystem.getShaderFogColor(), 0, skyFogColor, 0, 4);
            return;
        }
        op.call(args);
    }

    /** NeoForge's AFTER_SKY stage, right after the sky call: held with the sky. */
    public static boolean holdStage(Operation<Void> op, Object[] args) {
        if (!deferred) {
            return false;
        }
        stageOp = op;
        stageArgs = args;
        return true;
    }

    /** Right after compileSections: this frame's graph and meshes are final; decide, draw a held sky if needed. */
    public static void decide(LevelRenderer lr, double camX, double camY, double camZ) {
        boolean wasDeferred = deferred;
        deferred = false;
        boolean hidden = false;
        try {
            if (fillWanted() && !capturedFrustum) {
                var acc = (LevelRendererSkyAccess) lr;
                var graph = acc.antimatter$oledGraph();
                ViewArea area = acc.antimatter$oledViewArea();
                var mc = Minecraft.getInstance();
                boolean smartCull = mc.smartCull;
                if (graph != null && area != null && mc.level != null && smartCull && !SkyReach.unstable(graph)) {
                    boolean watch = ee.vance.antimatter.probe.Watch.on();
                    long t0 = watch ? System.nanoTime() : 0;
                    long before = REACH.fills;
                    REACH.update(mc.level, area, graph, camX, camY, camZ, mc.level.effects().getCloudHeight(), frustum);
                    if (watch && REACH.fills != before) {
                        searches++;
                        searchNs += System.nanoTime() - t0;
                    }
                    hidden = REACH.valid && !REACH.skyVisible;
                } else {
                    REACH.invalidate();
                }
            } else {
                REACH.invalidate();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.OLED_SKY, t);
            REACH.invalidate();
            hidden = false;
        }
        decided = true;
        frames++;
        lastHidden = hidden;
        if (!wasDeferred) {
            return;
        }
        // the held sky: draw it now (with its own fog) if a line can reach it, then the held stage event
        float tStart = RenderSystem.getShaderFogStart();
        float tEnd = RenderSystem.getShaderFogEnd();
        FogShape tShape = RenderSystem.getShaderFogShape();
        float[] c = RenderSystem.getShaderFogColor();
        float tr = c[0], tg = c[1], tb = c[2], ta = c[3];
        RenderSystem.setShaderFogStart(skyFogStart);
        RenderSystem.setShaderFogEnd(skyFogEnd);
        RenderSystem.setShaderFogShape(skyFogShape);
        RenderSystem.setShaderFogColor(skyFogColor[0], skyFogColor[1], skyFogColor[2], skyFogColor[3]);
        try {
            if (hidden) {
                skySkipped++;
                skippedSkyState(skyArgs);
            } else {
                skyLate++;
                RenderSystem.setShader(GameRenderer::getPositionShader);
                skyOp.call(skyArgs);
            }
            if (stageOp != null) {
                stageOp.call(stageArgs);
            }
        } finally {
            skyOp = null;
            skyArgs = null;
            stageOp = null;
            stageArgs = null;
            RenderSystem.setShaderFogStart(tStart);
            RenderSystem.setShaderFogEnd(tEnd);
            RenderSystem.setShaderFogShape(tShape);
            RenderSystem.setShaderFogColor(tr, tg, tb, ta);
        }
    }

    /** The cloud call in renderLevel: false skips it. */
    public static boolean clouds() {
        cloudFrames++;
        var level = Minecraft.getInstance().level;
        if (decided && ready() && cloudsOk && REACH.valid && !REACH.cloudsVisible && level != null && vanillaEffects(level)) {
            cloudsSkipped++;
            if (!Float.isNaN(level.effects().getCloudHeight())) {
                net.minecraft.client.renderer.FogRenderer.levelFogColor(); // the one state vanilla's cloud pass leaves behind
            }
            return false;
        }
        return true;
    }

    /** The dimension draws vanilla's sky and clouds (no mod's custom sky or cloud renderer behind them). */
    private static boolean vanillaEffects(net.minecraft.client.multiplayer.ClientLevel level) {
        return level.effects().getClass().getName().startsWith("net.minecraft.");
    }

    /**
     * A skipped sky leaves the render state a drawn one leaves (shader colour, depth mask, blend), so whatever runs
     * next (NeoForge's AFTER_SKY stage, mods) starts from the same state as in vanilla.
     */
    private static void skippedSkyState(Object[] args) {
        var mc = Minecraft.getInstance();
        var level = mc.level;
        if (level == null || level.effects().skyType() == net.minecraft.client.renderer.DimensionSpecialEffects.SkyType.NONE
                || Boolean.TRUE.equals(args[5]) || !(args[4] instanceof net.minecraft.client.Camera cam)) {
            return; // vanilla's sky draws nothing here either
        }
        var fog = cam.getFluidInCamera();
        if (fog == net.minecraft.world.level.material.FogType.LAVA || fog == net.minecraft.world.level.material.FogType.POWDER_SNOW) {
            return;
        }
        if (cam.getEntity() instanceof net.minecraft.world.entity.LivingEntity le
                && (le.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS) || le.hasEffect(net.minecraft.world.effect.MobEffects.DARKNESS))) {
            return;
        }
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        RenderSystem.depthMask(true);
        RenderSystem.disableBlend();
        if (level.effects().skyType() == net.minecraft.client.renderer.DimensionSpecialEffects.SkyType.NORMAL) {
            RenderSystem.defaultBlendFunc();
            net.minecraft.client.renderer.FogRenderer.levelFogColor();
        }
    }

    /** renderSnowAndRain HEAD. */
    public static void rainBegin(double camY, double camZ) {
        rainActive = decided && ready() && rainOk && frustum != null && !capturedFrustum;
        rainCamY = camY;
        rainR = Minecraft.useFancyGraphics() ? 10 : 5;
    }

    /**
     * The column's heightmap value, or a value that makes vanilla's own range empty when nothing of the column can
     * be seen (vanilla then skips it, as it does for columns under a roof above the camera).
     */
    public static int rainColumn(int x, int z, int height) {
        if (!rainActive) {
            return height;
        }
        try {
            int j = net.minecraft.util.Mth.floor(rainCamY);
            int lo = Math.max(j - rainR, height);
            int hi = Math.max(j + rainR, height);
            if (lo == hi) {
                return height; // vanilla draws nothing here anyway
            }
            rainColumns++;
            // the column's quads stay inside [x, x+1] x [lo, hi] x [z, z+1]; half a block of margin
            if (!((FrustumSkyAccess) frustum).antimatter$oledCube(x - 0.5, lo - 0.5, z - 0.5, x + 1.5, hi + 0.5, z + 1.5)) {
                rainSkipped++;
                return Integer.MAX_VALUE;
            }
            if (REACH.valid && REACH.complete) {
                boolean any = false;
                // a line reaches the column's quads only through its own open blocks (the quads fill [x, x+1] x [lo, hi]);
                // every open block of a seal lies in a drawn section, so a section without any holds none
                for (int sy = lo >> 4; sy <= hi >> 4 && !any; sy++) {
                    if (REACH.reachedSection(x >> 4, sy, z >> 4)) {
                        for (int y = Math.max(lo, sy << 4); y <= Math.min(hi, (sy << 4) + 15) && !any; y++) {
                            any = REACH.open(x, y, z);
                        }
                    }
                }
                if (!any) {
                    rainSkipped++;
                    return Integer.MAX_VALUE;
                }
            }
            return height;
        } catch (Throwable t) {
            Guard.fail(Feature.OLED_SKY, t);
            rainActive = false;
            return height;
        }
    }

    /** True while the last proof found every sight line ending on drawn terrain (other OLED parts). */
    public static boolean sealed() {
        return REACH.valid && REACH.complete && !REACH.skyVisible;
    }

    /** Sealed, proven on this frame's meshes (after compileSections of this frame). */
    static boolean sealedThisFrame() {
        return decided && sealed();
    }

    /** Some section in the range holds an open block (only meaningful while {@link #sealedThisFrame()}); true when unsure. */
    static boolean anyReachedSection(int sx0, int sy0, int sz0, int sx1, int sy1, int sz1) {
        if ((long) (sx1 - sx0 + 1) * (sy1 - sy0 + 1) * (sz1 - sz0 + 1) > 64) {
            return true;
        }
        for (int x = sx0; x <= sx1; x++) {
            for (int y = sy0; y <= sy1; y++) {
                for (int z = sz0; z <= sz1; z++) {
                    if (REACH.reachedSection(x, y, z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** A block a sight line can pass through (only meaningful while {@link #sealedThisFrame()}). */
    static boolean openBlock(int x, int y, int z) {
        return REACH.open(x, y, z);
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT,
                "oled sky %s: %d frames, sky skipped %d, drawn late %d; clouds skipped %d of %d; rain columns skipped %d of %d; %d proof updates %.2f ms avg, last fill %d frames (%.1f ms wall): %s (%d open blocks, %d sections read)",
                Feature.OLED_SKY.on() ? "on" : "off", frames, skySkipped, skyLate, cloudsSkipped, cloudFrames, rainSkipped, rainColumns,
                searches, searches == 0 ? 0.0 : searchNs / 1e6 / searches, REACH.lastSlices, REACH.lastNs / 1e6, REACH.why, REACH.filled, REACH.sectionsRead)
                + String.format(java.util.Locale.ROOT, "; %d frames with open sky above the camera (no fill)", REACH.openSky)
                + ", offscreen sky quads " + hiddenQuads
                + String.format(java.util.Locale.ROOT, "; meshes: %d rebuilds run, %d compiled sections stamped, %d published, %d with a task number",
                OledSection.COUNTS.get(0), OledSection.COUNTS.get(1), OledSection.COUNTS.get(2), OledSection.COUNTS.get(3));
    }
}
