package rip.antimatter.api;

import net.minecraft.client.gui.screens.Screen;

import java.util.function.Function;

/**
 * The seam for the add-on that draws the world with a shader pack (Antimatter Shaders), for Minecraft 26.x. This part
 * holds what both sides must agree on whatever the renderer does: is a pack on, the settings the player finds in Video
 * Settings, and the terrain data a pack asks for. Any thread may read, only the render thread writes.
 */
public final class ShaderBridge {
    private static volatile boolean packActive;
    private static volatile TerrainVertex terrainVertex;

    private ShaderBridge() {
    }

    // ---------------------------------------------------------------- state

    /** The world is drawn through a shader pack now: what assumes the game's own frame steps aside. */
    public static void setPackActive(boolean on) {
        here = true;
        packActive = on;
    }

    public static boolean packActive() {
        return packActive;
    }

    /** The add-on's list of packs: a button on the Options screen and rows in Video Settings open it. */
    public static void registerScreen(Function<Screen, Screen> factory) {
        here = true;
        rip.antimatter.client.SettingsScreen.registerShaderPacks(factory);
    }

    // ---------------------------------------------------------------- settings

    /**
     * Shadow quality for shader packs. {@code resolution}: percent of the pack's shadowMapResolution (100: the pack's own);
     * {@code distance}: cap in blocks on its shadowDistance (0: the pack's own); {@code mode}: auto, off, 75 or 50;
     * {@code reason}: why, for the log.
     */
    public record ShadowQuality(String mode, int resolution, int distance, String reason) {
        /** True when the pack's own values apply unchanged. */
        public boolean packValues() {
            return resolution >= 100 && distance <= 0;
        }
    }

    /** The player's choice in Video Settings, or Auto's for this graphics device. Cached: may be asked every frame. */
    public static ShadowQuality shadowQuality() {
        return rip.antimatter.scale.ShadowQuality.current();
    }

    /**
     * Fast Rendering of shader packs as it applies on this computer: 0 off, 1 the add-on chooses the size by the lines of the
     * window, anything else the part of the width and height a pack draws, in percent. Always 0 where it would not be faster
     * ({@code HardwareDefaults.fastFits}), whatever the player's file says. May be asked every frame.
     */
    public static int fastRendering() {
        if (!rip.antimatter.early.HardwareDefaults.fastFits(rip.antimatter.machine.Machine.gpuKind)) return 0;
        String mode = rip.antimatter.core.Config.fastRendering;
        // Whoever turned Render Scale off wants every pixel, with a shader pack too: Auto is off then.
        if (mode.equals("off") || mode.equals("auto") && !rip.antimatter.core.Config.fileValue(rip.antimatter.core.Feature.RENDER_SCALE)) return 0;
        return mode.equals("auto") ? 1 : Integer.parseInt(mode);
    }

    /** Anti-Aliasing of Video Settings: packs that leave it to the add-on put their picture together from several frames, at every size. */
    public static boolean antiAlias() {
        return rip.antimatter.core.Feature.ANTI_ALIAS.on() && !rip.antimatter.core.Config.safeMode();
    }

    /**
     * Whether the shadow map of a pack may be shown for more than one frame while the sun or the camera moves. False: it is drawn in every frame, with that frame's own light, as Iris and
     * OptiFine do it. May be asked every frame.
     */
    public static boolean shadowReuse() {
        return rip.antimatter.core.Config.shadowReuse;
    }

    /**
     * The scale per axis the pack's world is to be drawn at (0.5 to 1, down to 0.4 once the add-on declared it with
     * {@link #declareRenderScaleFloor}; 1: off): the player's choice, or Auto's for this device. May change in every frame.
     */
    public static float renderScale() {
        return rip.antimatter.scale.RenderScale.packFactor();
    }

    /** The lowest scale in percent the add-on draws a pack at. */
    public static void declareRenderScaleFloor(int percent) {
        rip.antimatter.scale.RenderScale.declarePackFloor(percent);
    }

    /** How strongly the picture is sharpened when a scaled world is brought to the window's size (0: off, up to 1). */
    public static float upscaleSharpening() {
        return rip.antimatter.scale.Sharpen.strength();
    }

    /** A finished, scaled picture of the world onto all of {@code to} (another size), with the player's sharpening. */
    public static void upscale(com.mojang.blaze3d.pipeline.RenderTarget from, com.mojang.blaze3d.pipeline.RenderTarget to) {
        rip.antimatter.scale.Upscale.color(from, to);
    }

    /** Benchmark: a scale in percent for this session, 0 ends it. */
    public static void renderScaleOverride(int percent) {
        rip.antimatter.scale.RenderScale.sessionOverride(percent);
    }

    /** Benchmark: the measured scales in percent for this graphics device; Auto takes them from now on. */
    public static void storeMeasuredRenderScale(int plain, int pack) {
        rip.antimatter.scale.RenderScale.storeMeasured(plain, pack);
    }

    // ---------------------------------------------------------------- terrain data of a pack

    /** Layer codes of {@link TerrainVertex#layer}: this version has no mipped cutout layer of its own, 2 counts as 3. */
    public static final int LAYER_SOLID = 1, LAYER_CUTOUT_MIPPED = 2, LAYER_CUTOUT = 3, LAYER_TRANSLUCENT = 4;
    /** Block id of a state no block.properties line names. */
    public static final int NO_ID = -1;

    /**
     * What a selected pack wants to know about each block: its id ({@code blockIds}, by {@code Block.BLOCK_STATE_REGISTRY}
     * id; null: none), the layer it moves it to ({@code layers}, 0: its own; null: none move), and which attributes its
     * programs read ({@code ATTR_*}). Read by the section builders on worker threads.
     */
    public record TerrainVertex(int[] blockIds, byte[] layers, int attributes) {
        public int blockId(net.minecraft.world.level.block.state.BlockState state) {
            int[] ids = blockIds;
            if (ids == null) return NO_ID;
            int i = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.getId(state);
            return i >= 0 && i < ids.length ? ids[i] : NO_ID;
        }

        public int layer(net.minecraft.world.level.block.state.BlockState state) {
            byte[] l = layers;
            if (l == null) return 0;
            int i = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.getId(state);
            return i >= 0 && i < l.length ? l[i] : 0;
        }

        /** Other sections are needed for the other one: ids, layers or attributes differ. */
        public boolean same(TerrainVertex o) {
            return this == o || o != null && attributes == o.attributes && java.util.Arrays.equals(blockIds, o.blockIds) && java.util.Arrays.equals(layers, o.layers);
        }
    }

    /** The pack's programs read mc_midTexCoord, at_tangent, at_midBlock, or its own vertex colour (separateAo, oldLighting=false). */
    public static final int ATTR_MID_TEX = 1, ATTR_TANGENT = 2, ATTR_MID_BLOCK = 4, ATTR_COLOR = 8;

    /**
     * What land has to carry for a shader pack, in the bytes the game leaves free (written by mesher/Build, or by the
     * add-on's patches on the game's compiler). {@code moves}: by block state number the layer a pack draws it in
     * (0 its own, 1 solid, 2 and 3 with holes, 4 translucent), null for most packs.
     */
    public record Land(byte[] moves) {
    }

    private static volatile Land land;
    private static volatile boolean here, landSpoken;

    /**
     * Not null as long as a pack is chosen, also while it is switched off by its key: turning it on again builds no
     * land, so all land has to have the data by then. Set it before the land is built anew.
     */
    public static void setLand(Land l) {
        landSpoken = true;
        land = l;
    }

    public static Land land() {
        return land;
    }

    /** An add-on is here that never said what land has to carry: only the game's compiler, which it patches, knows. */
    public static boolean landUnknown() {
        return here && !landSpoken;
    }

    /** Sets (null: none) the selected pack's terrain data; the caller has every section built again when it differs. */
    public static void setTerrainVertex(TerrainVertex v) {
        terrainVertex = v;
    }

    public static TerrainVertex terrainVertex() {
        return terrainVertex;
    }
}
