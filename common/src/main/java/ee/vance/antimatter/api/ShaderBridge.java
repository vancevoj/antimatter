package ee.vance.antimatter.api;

import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.util.Optional;

/**
 * The seam for an add-on that draws the world with its own shader programs (Antimatter Shaders). Antimatter's own
 * paths keep working on whatever {@link ShaderInstance} the game hands them; this bridge only tells them where the
 * add-on's shader sources live and lets the add-on upload its own uniforms into the copies Antimatter makes of its
 * programs (the terrain multi-draw variants). Nothing here runs while no host is registered: every hook is one null
 * check. Render thread only, except {@link #packActive()}.
 */
public final class ShaderBridge {
    /** The add-on side. */
    public interface Host {
        default boolean terrainSampleDrawn() { return false; }

        /**
         * A shader resource (core shader json, vertex or fragment source) of a host shader instance that is not in the
         * resource manager, or empty. Antimatter reads a shader's json by the instance's name before it builds a variant.
         */
        Optional<Resource> resource(ResourceLocation location);

        /**
         * True when the host uploads this uniform itself into Antimatter's copies of {@code from} (see
         * {@link #onUse}), so Antimatter never copies it from the host's program (a read back from the driver).
         */
        boolean ownsUniform(ShaderInstance from, String name);

        /**
         * Antimatter made its copy of {@code from} current (GL program {@code program}, already applied with vanilla's
         * uniforms and samplers): upload everything {@link #ownsUniform} claims. Called once per copy and layer.
         */
        void onUse(ShaderInstance from, int program);

        /**
         * True when the shader program (vertex or fragment, by its name) of one of the host's instances may be kept on
         * disk and loaded instead of compiled next time (shaders.programCache). Its compile then waits for the link.
         */
        default boolean cacheable(String programName) {
            return false;
        }

        /**
         * Antimatter draws block entities itself (replay of static ones: cached buffers per chunk section, drawn per
         * render type at one point of the frame). {@code true} right before it sets up a render type's state there (so
         * the shader the host hands out is its block entity program), {@code false} when those draws are done.
         */
        default void blockEntityPass(boolean begin) {
        }

        /** The host's per-draw tag of a block entity (its blockEntityId, say); draws with equal tags may merge. */
        default int blockEntityTag(net.minecraft.world.level.block.entity.BlockEntity be) {
            return 0;
        }

        /**
         * Before draw: Antimatter issues a draw itself with {@code shader} applied and in use, for geometry tagged
         * {@code tag} ({@link #blockEntityTag}): the host sends its per-draw uniforms. Called only when the tag changed
         * since the last draw of that run of draws.
         */
        default void beforeDraw(ShaderInstance shader, int tag) {
        }

        /**
         * True when the host's terrain programs ({@link HostShader} instances) read the compact pack vertices (see
         * {@link #packCompact()}): a plain {@code in vec3 Position;} (and {@code in vec2 UV0;} if read at all) that the
         * store patches into its exact fixed point decode, and {@link #EXT_MID_TEX} times 2^-16 when the terrain vertex
         * is {@link TerrainVertex#packed()}. False (the default, older hosts): the store keeps float positions and the
         * full 32 byte pack stream for every pack.
         */
        default boolean decodesPackedTerrain() {
            return false;
        }

        /**
         * True when entities may be recorded on several cores while a pack is active and drawn together by tag and item:
         * the host leaves its per-entity state alone while something is written into a recorder ({@link #recording}),
         * names items with {@link #recordItem} there, and takes tag and item from {@link #beginTagged} when it is drawn.
         */
        default boolean crowds() {
            return false;
        }

        /** True when the only effects of this program are its outputs and its discards: no written depth, images or buffers. */
        default boolean onlyOutputs(ShaderInstance shader) {
            return false;
        }

        /** The host's per-draw tag of an entity (its entityId, say); draws with equal tags may merge. Game thread. */
        default int entityTag(net.minecraft.world.entity.Entity e) {
            return 0;
        }

        /** Whatever is drawn or written until {@link #endTagged} is of this tag and item. False: it is not to be drawn. */
        default boolean beginTagged(int tag, int item, net.minecraft.client.renderer.RenderType type) {
            return true;
        }

        default void endTagged() {
        }
    }

    /** These vertices are kept and drawn later, together with others: no state of the draw may be set for them now. */
    public static boolean recording(net.minecraft.client.renderer.MultiBufferSource buffers) {
        return ee.vance.antimatter.crowd.Crowd.recording(buffers);
    }

    /** What is recorded from here on belongs to this item, until {@link #recordItemEnd}. Only while {@link #recording}. */
    public static void recordItem(net.minecraft.client.renderer.MultiBufferSource buffers, int item) {
        ee.vance.antimatter.crowd.Crowd.recordItem(buffers, item);
    }

    public static void recordItemEnd(net.minecraft.client.renderer.MultiBufferSource buffers) {
        ee.vance.antimatter.crowd.Crowd.recordItemEnd(buffers);
    }

    /** Hands an entity to the crowd outside the game's own entity loop (a shadow map). False: draw it yourself. */
    public static boolean crowd(net.minecraft.client.renderer.entity.EntityRenderDispatcher dispatcher, net.minecraft.world.entity.Entity e, double x, double y, double z,
                                float yaw, float partial, com.mojang.blaze3d.vertex.PoseStack poses, net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        return ee.vance.antimatter.crowd.Crowd.take(dispatcher, e, x, y, z, yaw, partial, poses, buffers, light);
    }

    /** Draws everything {@link #crowd} has taken. */
    public static void crowdDraw() {
        ee.vance.antimatter.crowd.Crowd.finish();
    }

    /**
     * Compact pack vertices : with a host that
     * {@link Host#decodesPackedTerrain() decodes them}, the base stream keeps the exact fixed point layouts while a pack
     * is selected (positions off the 1/1024 grid stay floats), and a {@link TerrainVertex#packed() packed} terrain
     * vertex gets a pack stream with only the attributes the pack's programs declare, its mean UV as exact unsigned
     * 16 bit (or, for a section where that is not exact, the full 32 byte record with the mean UV times 2^16). Every
     * value a pack program reads is bit identical to the full layouts.
     */
    public static boolean packCompact() {
        return true;
    }

    /**
     * Marks a host's {@link ShaderInstance} subclass as safe for the render core's draw path: it changes nothing of
     * vanilla's protocol but adds work to {@code apply()} after calling {@code super.apply()} (and may add to
     * {@code clear()} after {@code super.clear()}). Its {@code apply()} is the host's "before draw" hook: vanilla's
     * immediate path, the render core and vertex buffer draws all call it right before the draw, after the draw's own
     * uniforms are set, so per-draw values (entity ids, render stage, alpha reference) go in there. Without this mark
     * the core leaves every draw of a foreign shader class to vanilla's path.
     */
    public interface HostShader {
    }

    private static volatile Host host;
    private static volatile boolean packActive;
    private static volatile boolean gpuTiming;

    /** {@link #verdict()}: not enough frames yet. */
    public static final int WARMING = 0;
    /** {@link #verdict()}: the frame waits on a cap or VSync; both sides have room. */
    public static final int IDLE = 1;
    /** {@link #verdict()}: the GPU is the limit (less GPU work makes frames sooner). */
    public static final int GPU_BOUND = 2;
    /** {@link #verdict()}: the CPU is the limit (less GPU work buys nothing). */
    public static final int CPU_BOUND = 3;
    /** {@link #verdict()}: neither side clearly. */
    public static final int BALANCED = 4;

    private ShaderBridge() {
    }

    /** Registers the host (one at a time; a later call replaces it). */
    public static void register(Host h) {
        host = h;
    }

    /** For the add-on's public distant terrain callback. Null unless the player opted in. */
    public static java.util.function.BooleanSupplier indoorTerrainCheck() {
        return ee.vance.antimatter.oled.IndoorView.install();
    }

    /** The registered host, or null. */
    public static boolean terrainSampleDrawn() {
        Host h = host;
        return h != null && h.terrainSampleDrawn();
    }

    public static Host host() {
        return host;
    }

    /**
     * The host renders through a shader pack right now: features that assume vanilla's frame targets step aside (the
     * direct present, which points the main target at the window's back buffer).
     */
    public static void setPackActive(boolean on) {
        packActive = on;
    }

    /** The optional add-on reads these on the render thread. Only the two DH settings change live. */
    public static boolean shaderTrial(String key) {
        return switch (key) {
            case "shaders.dhLighting" -> ee.vance.antimatter.core.Feature.DH_LIGHTING.on();
            case "shaders.dhBlend" -> ee.vance.antimatter.core.Feature.DH_BLEND.on();
            case "shaders.packInputs" -> ee.vance.antimatter.core.Feature.PACK_INPUTS.on();
            case "shaders.packMipmaps" -> ee.vance.antimatter.core.Feature.PACK_MIPMAPS.on();
            default -> false;
        };
    }

    public static boolean packActive() {
        return packActive;
    }

    // ---------------------------------------------------------------- render scale (render.scale)

    /**
     * The world's internal render scale while a shader pack renders, per axis (0.5 to 1, down to 0.4 for adaptive Auto
     * once the add-on declared it with {@link #declareRenderScaleFloor}; 1 = off): the player's Video Settings choice, or
     * Auto's choice for this graphics device, or the Benchmark's session value. 1 when render scale is off or in safe
     * mode. The core never scales while {@link #packActive()}, so the two never stack. Adaptive Auto may change it while
     * a pack runs: the add-on reads it every level frame and resizes only its screen sized targets.
     */
    public static float renderScale() {
        return ee.vance.antimatter.scale.RenderScale.packFactor();
    }

    /**
     * The add-on renders packs down to {@code percent} (per axis). Adaptive Auto for shader packs lowers below 50 percent
     * only after this (an older add-on clamps at 50 percent, so the core keeps its table value then). Any thread.
     */
    public static void declareRenderScaleFloor(int percent) {
        ee.vance.antimatter.scale.RenderScale.declarePackFloor(percent);
    }

    /** Benchmark: a session render scale in percent for the plain world and shader packs alike; 0 clears it. Never saved. */
    public static void renderScaleOverride(int percent) {
        ee.vance.antimatter.scale.RenderScale.sessionOverride(percent);
    }

    /**
     * Benchmark: the scales it measured for this graphics renderer, in percent (100 = off), kept in
     * config/antimatter-renderscale.properties. Auto prefers them over the hardware table; a value the player chose wins.
     */
    public static void storeMeasuredRenderScale(int plain, int pack) {
        ee.vance.antimatter.scale.RenderScale.storeMeasured(plain, pack);
    }

    // ---------------------------------------------------------------- upscale sharpening (render.upscaleSharpening)

    /**
     * The shared Upscale Sharpening strength (0 = off, up to 1) that applies while the render scale is under 100
     * percent: a launch override, the player's Video Settings choice, or Auto's half strength. 0 in safe mode.
     */
    public static float upscaleSharpening() {
        return ee.vance.antimatter.scale.Sharpen.strength();
    }

    /**
     * Upscales a finished scaled frame onto a full size vanilla render target with the shared sharpening: the color
     * texture {@code colorTexture} (its top left {@code width} x {@code height} of {@code textureWidth} x
     * {@code textureHeight}, RGBA8) onto all of {@code target}. Color only; depth and stencil are left to the caller.
     * Returns false without drawing when the image is not smaller than the target, sharpening is off, or the pass is
     * unavailable or failed: the caller then copies with its own linear blit. Render thread; GL state and framebuffer
     * bindings come back as they were.
     */
    public static boolean upscaleSharpened(int colorTexture, int width, int height, int textureWidth, int textureHeight,
                                           com.mojang.blaze3d.pipeline.RenderTarget target) {
        return ee.vance.antimatter.scale.Sharpen.upscale(colorTexture, width, height, textureWidth, textureHeight, target);
    }

    // ---------------------------------------------------------------- shadow quality (shaders.shadowQuality)

    /**
     * Shadow quality for shader packs. {@code resolution}: percent of the pack's shadowMapResolution (100 = the pack's
     * own); {@code distance}: cap in blocks on the pack's shadowDistance (0 = the pack's own); {@code mode}: auto, off,
     * 75 or 50; {@code reason}: why, for the log.
     */
    public record ShadowQuality(String mode, int resolution, int distance, String reason) {
        /** True when the pack's own values apply unchanged. */
        public boolean packValues() {
            return resolution >= 100 && distance <= 0;
        }
    }

    /**
     * The shadow quality while a shader pack renders: a launch override, the player's Video Settings choice, or Auto's
     * choice for this graphics device (a Benchmark measurement for this renderer first, then the hardware table). The
     * pack's own values in safe mode. Cached in the core, so it may be asked every frame to notice a change.
     */
    public static ShadowQuality shadowQuality() {
        return ee.vance.antimatter.scale.ShadowQuality.current();
    }

    /**
     * Fast Rendering of shader packs as it applies on this computer: 0 off, 1 the add-on chooses the size by the lines of the
     * window, anything else the part of the width and height a pack draws, in percent. Always 0 where it would not be faster
     * ({@code HardwareDefaults.fastFits}), whatever the player's file says. May be asked every frame.
     */
    public static int fastRendering() {
        if (!ee.vance.antimatter.early.HardwareDefaults.fastFits(ee.vance.antimatter.machine.Machine.gpuKind)) return 0;
        String mode = ee.vance.antimatter.core.Config.fastRendering;
        // Whoever turned Render Scale off wants every pixel, with a shader pack too: Auto is off then.
        if (mode.equals("off") || mode.equals("auto") && !ee.vance.antimatter.core.Config.fileValue(ee.vance.antimatter.core.Feature.RENDER_SCALE)) return 0;
        return mode.equals("auto") ? 1 : Integer.parseInt(mode);
    }

    /**
     * Whether the shadow map of a pack may be shown for more than one frame while the sun or the camera moves. False: it is drawn in every frame, with that frame's own light, as Iris and
     * OptiFine do it. May be asked every frame.
     */
    public static boolean shadowReuse() {
        return ee.vance.antimatter.core.Config.shadowReuse;
    }

    /**
     * Benchmark: the shadow quality it measured for this graphics renderer (resolution percent, 100 = the pack's;
     * distance cap in blocks, 0 = the pack's), kept in config/antimatter-shadowquality.properties. Auto prefers it over
     * the hardware table; a value the player chose wins.
     */
    public static void storeMeasuredShadowQuality(int resolution, int distance) {
        ee.vance.antimatter.scale.ShadowQuality.storeMeasured(resolution, distance);
    }

    /**
     * The host made shader programs this frame (a pack loaded or one of its programs compiled): the stall watch reads a
     * long first draw with them as driver compile work, not as a GPU hang. Render thread.
     */
    public static void programsMade() {
        ee.vance.antimatter.probe.CompileWindow.programsMade();
    }

    // ---------------------------------------------------------------- program cache for a host's own programs

    /**
     * Key of a raw program of the host on this driver (its sources, attribute bindings and anything else that decides
     * what it compiles to), or null when the driver keeps no program binaries (shaders.programCache off). Render thread.
     */
    public static String programKey(String... parts) {
        return ee.vance.antimatter.gpu.gl.ProgramCache.on() ? ee.vance.antimatter.gpu.gl.ProgramCache.key(parts) : null;
    }

    /** Links {@code program} from the cache: true when linked (no compile needed), false to compile it. */
    public static boolean loadProgram(int program, String key) {
        return key != null && (ee.vance.antimatter.gpu.gl.ProgramCache.ready(program, key) || ee.vance.antimatter.gpu.gl.ProgramCache.load(program, key));
    }

    /** Before {@code glLinkProgram} of a program that will be saved. */
    public static void beforeLink(int program, String key) {
        if (key != null) {
            ee.vance.antimatter.gpu.gl.ProgramCache.retrievable(program);
        }
    }

    /** After a successful link: its binary goes to disk. */
    public static void saveProgram(int program, String key) {
        if (key != null) {
            ee.vance.antimatter.gpu.gl.ProgramCache.save(program, key);
        }
    }

    /**
     * Since 0.5.20. A program the host's {@code ShaderInstance} will link soon from exactly these sources (as the driver gets them, every preprocessor
     * done): the driver compiles and links it now while the frames go on, and the instance finds it finished. {@code attributes}: the names of
     * the vertex format's elements in their order. {@code gsh}: a geometry stage the instance gets when its stages are attached, or null; the
     * vertex source has to name it then (in a comment), it is all the instance is known by. Nothing is thrown for sources that do not compile:
     * the instance's own link says so. False when the driver keeps no program binaries; nothing was started and the instance compiles as always.
     * Render thread.
     */
    public static boolean startProgram(String vsh, String gsh, String fsh, java.util.List<String> attributes) {
        try {
            return ee.vance.antimatter.gpu.gl.ProgramCache.startAhead(vsh, gsh, fsh, attributes);
        } catch (Throwable t) {
            ee.vance.antimatter.core.Guard.fail(ee.vance.antimatter.core.Feature.SHADER_CACHE, t);
            return false;
        }
    }

    /**
     * Since 0.5.20. The same for a raw program of the host under its {@link #programKey}: {@link #loadProgram} finds it in memory, and waits when it is
     * being made just then ({@link #programsRunning} says when there is nothing to wait for). {@code attributes}: the names bound to 0, 1 and so on.
     */
    public static boolean startProgram(String key, String vsh, String gsh, String fsh, java.util.List<String> attributes) {
        return startRaw(key, vsh, gsh, fsh, null, attributes);
    }

    /** Since 0.5.20. The same for a compute program. */
    public static boolean startCompute(String key, String csh) {
        return startRaw(key, null, null, null, csh, java.util.List.of());
    }

    private static boolean startRaw(String key, String vsh, String gsh, String fsh, String csh, java.util.List<String> attributes) {
        try {
            return key != null && ee.vance.antimatter.gpu.gl.ProgramCache.startAhead(key, vsh, gsh, fsh, csh, attributes);
        } catch (Throwable t) {
            ee.vance.antimatter.core.Guard.fail(ee.vance.antimatter.core.Feature.SHADER_CACHE, t);
            return false;
        }
    }

    /**
     * Since 0.5.20. The same for the copies the terrain store makes of a host's program for a chunk layer. {@code otherCamera}: it is for {@link #drawTerrain}
     * (the shadow pass). {@code onlyOutputs}: an opaque layer of which {@link Host#onlyOutputs} will say so.
     */
    public static boolean startTerrain(String vsh, String gsh, String fsh, boolean otherCamera, boolean onlyOutputs) {
        try {
            return ee.vance.antimatter.terrain.Terrain.startCopies(vsh, gsh, fsh, otherCamera, onlyOutputs);
        } catch (Throwable t) {
            ee.vance.antimatter.core.Guard.fail(ee.vance.antimatter.core.Feature.SHADER_CACHE, t);
            return false;
        }
    }

    /**
     * Since 0.5.20. The copies of a host's finished program for a chunk layer are made now, before the pack is drawn with ({@link #packActive} still says no), so
     * that the first picture does not have to. The layer goes on with the program it has. Takes some 20 ms: one a frame. The host has to know the program already
     * ({@link Host#resource}, {@link Host#ownsUniform}, {@link Host#onlyOutputs}). {@code otherCamera}: as in {@link #startTerrain}. Render thread.
     */
    public static void makeTerrain(ShaderInstance shader, net.minecraft.client.renderer.RenderType layer, boolean otherCamera) {
        try {
            ee.vance.antimatter.terrain.Terrain.makeCopies(shader, layer, otherCamera);
        } catch (Throwable t) {
            ee.vance.antimatter.core.Log.warn("Terrain copies ahead: " + t); // the first picture makes them
        }
    }

    /**
     * Since 0.5.20. Once a frame while something was started: takes in what the driver has finished (for about 2 ms at most) and returns how many programs
     * it still works on. Never waits. On a driver that compiles only when called, each call makes one program.
     */
    public static int programsRunning() {
        try {
            return ee.vance.antimatter.gpu.gl.ProgramCache.pollAhead();
        } catch (Throwable t) {
            ee.vance.antimatter.core.Guard.fail(ee.vance.antimatter.core.Feature.SHADER_CACHE, t);
            return 0;
        }
    }

    /** Since 0.5.20. What was started will not be needed (another pack was chosen meanwhile). */
    public static void forgetPrograms() {
        ee.vance.antimatter.gpu.gl.ProgramCache.forgetAhead();
    }

    /** Since 0.5.20. The game measures itself (Antimatter Benchmark): what can wait should not begin now. */
    public static boolean measuring() {
        return ee.vance.antimatter.bench.Bench.running();
    }

    /** One line for logs: programs loaded from disk and compiled this session. */
    public static String programCacheStats() {
        return ee.vance.antimatter.gpu.gl.ProgramCache.stats();
    }

    // ------------------------------------------------------------------ terrain from another camera (shadow pass)

    /** {@link #drawTerrain} flag: sections in this camera's volume are built and kept (OLED world) like seen ones. */
    public static final int TERRAIN_KEEP_BUILT = ee.vance.antimatter.terrain.ShadowDraw.KEEP_BUILT;
    /** {@link #drawTerrain} flag: no frustum test, only the distance (a pack's {@code shadow.culling=false}). */
    public static final int TERRAIN_NO_FRUSTUM = ee.vance.antimatter.terrain.ShadowDraw.NO_FRUSTUM;

    /**
     * Draws one chunk layer of Antimatter's terrain store from another camera (a shadow pass) into the framebuffer and
     * render state that are current (the caller sets up the layer's render type and binds its target): every built
     * section inside {@code projection * view} and within {@code distance} blocks of the camera horizontally (0: no
     * limit), with its own section list (no cave graph, no occlusion, no face skip), regions nearest that camera first.
     * Positions are camera relative like vanilla's (ChunkOffset is section origin minus {@code camX, camY, camZ}), so
     * {@code view} maps camera relative space to the other camera. {@code shader} is the host's shader for this layer
     * (Antimatter makes and keeps its multi-draw copy, see {@link #releaseShader}); vanilla's uniforms are set from
     * {@code view} and {@code projection}, then {@link Host#onUse} runs. Calls with the same frame, matrices and camera
     * share one section list. Returns the sections drawn, or -1 when the store cannot draw this layer (store off or
     * restarting, layer drawn by vanilla, shader not patchable): the caller then has no terrain from it this frame.
     */
    public static int drawTerrain(org.joml.Matrix4f view, org.joml.Matrix4f projection, double camX, double camY, double camZ,
                                  double distance, net.minecraft.client.renderer.RenderType layer, ShaderInstance shader, int flags) {
        return ee.vance.antimatter.terrain.ShadowDraw.draw(view, projection, camX, camY, camZ, distance, layer, shader, flags);
    }

    /**
     * {@link #drawTerrain} for one part of a map spread over several frames: only the sections of part {@code part} of
     * {@code parts} (a fixed split by section position, so every section is in exactly one part while the list changes
     * between the frames, even over a grid). Parts of one map share one section list while the camera, the matrices and
     * the store are unchanged.
     */
    public static int drawTerrain(org.joml.Matrix4f view, org.joml.Matrix4f projection, double camX, double camY, double camZ,
                                  double distance, net.minecraft.client.renderer.RenderType layer, ShaderInstance shader, int flags,
                                  int part, int parts) {
        return ee.vance.antimatter.terrain.ShadowDraw.draw(view, projection, camX, camY, camZ, distance, layer, shader, flags, part, parts);
    }

    /** A counter that moves whenever a section mesh in the terrain store changes (built, rebuilt or freed). */
    public static long terrainVersion() {
        return ee.vance.antimatter.terrain.ShadowDraw.version();
    }

    /**
     * True when a section mesh changed since {@link #terrainVersion} returned {@code version}, inside the volume of the
     * last {@link #drawTerrain} section list (also when more changed than Antimatter remembers, or nothing was drawn).
     */
    public static boolean terrainChangedSince(long version) {
        return ee.vance.antimatter.terrain.ShadowDraw.changedSince(version);
    }

    /**
     * Horizontal distance in blocks from the last {@link #drawTerrain} camera to the nearest section mesh that changed
     * since {@code version} inside that list's volume: infinity when none did, 0 when Antimatter cannot tell. Lets a
     * host react at once to edits near the player and batch the stream of far changes while terrain loads.
     */
    public static double terrainChangeDistance(long version) {
        return ee.vance.antimatter.terrain.ShadowDraw.changeDistance(version);
    }

    /** One line of numbers about drawing terrain from another camera (lists, their cost, draws, builds), for logs. */
    public static String terrainStats() {
        return ee.vance.antimatter.terrain.ShadowDraw.line();
    }

    /** The host closed a shader it gave {@link #drawTerrain}: Antimatter's copy of it goes too. Render thread. */
    public static void releaseShader(ShaderInstance shader) {
        ee.vance.antimatter.terrain.ShadowDraw.release(shader);
    }

    // ------------------------------------------------------------------ frame facts (Antimatter's frame governor)

    /**
     * The host scales its own GPU work and wants whole-frame GPU times: Antimatter keeps its frame timer queries on
     * (two timestamps a frame) so {@link #gpuFrameNs()} and {@link #verdict()} see the GPU. Off: they run only while
     * someone looks (F3, /antimatter).
     */
    public static void setGpuTiming(boolean on) {
        gpuTiming = on;
    }

    public static boolean gpuTiming() {
        return gpuTiming;
    }

    /** What limits the frame right now: {@link #WARMING}, {@link #IDLE}, {@link #GPU_BOUND}, {@link #CPU_BOUND}, {@link #BALANCED}. */
    public static int verdict() {
        return switch (ee.vance.antimatter.frame.Governor.verdict()) {
            case WARMING -> WARMING;
            case IDLE -> IDLE;
            case GPU_BOUND -> GPU_BOUND;
            case CPU_BOUND -> CPU_BOUND;
            case BALANCED -> BALANCED;
        };
    }

    /** Average time between frame begins, in ns (0 while warming). */
    public static double frameIntervalNs() {
        return ee.vance.antimatter.frame.Governor.intervalNs();
    }

    /** Average CPU time of a frame (begin to submit, background work excluded), in ns. */
    public static double cpuFrameNs() {
        return ee.vance.antimatter.frame.Governor.cpuNs();
    }

    /** Average GPU time of a frame in ns, 0 when not measured (no timer queries, or timing off). */
    public static double gpuFrameNs() {
        return ee.vance.antimatter.frame.GpuTimer.supported() ? ee.vance.antimatter.frame.GpuTimer.gpuTime() : 0;
    }

    /**
     * The frame interval the player asked for: the frame limit when one is set, else the display's refresh (VSync or
     * uncapped: frames beyond the refresh are never seen), 60 Hz when unknown. In ns.
     */
    public static double targetIntervalNs() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        int hz = ee.vance.antimatter.machine.Machine.refreshHz > 0 ? ee.vance.antimatter.machine.Machine.refreshHz : 60;
        int cap = mc.options.framerateLimit().get();
        if (ee.vance.antimatter.early.FpsCap.limits(cap) && !(mc.options.enableVsync().get() && cap > hz)) {
            hz = cap;
        }
        return 1e9 / hz;
    }

    /**
     * Changes at every frame start and swap and whenever a GL program may have been linked again (any link or delete
     * through vanilla's wrappers, other mods relinking shaders included): uniform values and sampler units a host
     * remembers sending to its programs are stale after a change and must be sent again. Render thread.
     */
    public static int programEpoch() {
        return ee.vance.antimatter.rendercore.FastShader.programEpoch;
    }

    /** A resource from the host first, then the resource manager's. */
    public static Optional<Resource> resource(net.minecraft.server.packs.resources.ResourceProvider rm, ResourceLocation loc) {
        Host h = host;
        if (h != null) {
            Optional<Resource> r = h.resource(loc);
            if (r.isPresent()) {
                return r;
            }
        }
        return rm.getResource(loc);
    }

    // ---------------------------------------------------------------- terrain vertices for a pack

    /**
     * A selected shader pack's per vertex data (on or off with K alike, so K never rebuilds terrain): while one is set,
     * every terrain page carries a second vertex stream beside vanilla's (UV2 exactly, Normal, then the
     * {@link #EXT_STRIDE_BYTES} bytes of the {@code EXT_*} attributes), bound only while {@link #packActive()}: with
     * shaders off the store draws exactly what it draws without a host (compact 28 byte vertices), fetching nothing
     * more. Set it for any selected pack whose terrain programs read Normal or these attributes (null when none is
     * selected). Read by the mesher on worker threads at every compile. A new value with other block ids makes the store
     * rebuild its sections in the background (the old meshes draw meanwhile); the same ids or K rebuild nothing.
     *
     * @param blockIds the pack's id (0 to 65534) for each block state, by {@code Block.BLOCK_STATE_REGISTRY} id
     *                 ({@link #NO_ID} for none); null: every state has none
     */
    public record TerrainVertex(int[] blockIds, byte[] layers, int attributes) {
        /** No layer moves. */
        public TerrainVertex(int[] blockIds) {
            this(blockIds, null, FULL);
        }

        /** The full pack stream (every attribute, float mean UV): what hosts before {@link #packed()} existed get. */
        public TerrainVertex(int[] blockIds, byte[] layers) {
            this(blockIds, layers, FULL);
        }

        /**
         * The pack stream may be packed ({@link #packCompact()}): {@link #attributes} is the set of {@code ATTR_*}
         * attributes some program of the pack declares (the others are left out of the stream), and the programs read
         * {@link #EXT_MID_TEX} times 2^-16.
         */
        public boolean packed() {
            return attributes != FULL;
        }

        /** The pack's programs read this {@code ATTR_*} attribute (always true for a full terrain vertex). */
        public boolean reads(int attr) {
            return attributes == FULL || (attributes & attr) != 0;
        }

        /**
         * The {@code ATTR_*} attributes the programs drawing one chunk layer ({@code LAYER_*} code: its gbuffers program
         * and its shadow program) declare, when the host gave them per layer ({@link #layered}); else, and for any other
         * layer, those of every program. {@link #FULL} for a full terrain vertex.
         */
        public int layerAttributes(int layerCode) {
            if (!packed()) return FULL;
            if ((attributes & ATTR_LAYERED) == 0 || layerCode < LAYER_SOLID || layerCode > LAYER_TRANSLUCENT) return attributes & 15;
            return attributes >>> 4 * layerCode & 15;
        }

        /** The pack's id of this block state, or {@link #NO_ID}. */
        public int blockId(net.minecraft.world.level.block.state.BlockState state) {
            int[] ids = blockIds;
            if (ids == null) {
                return NO_ID;
            }
            int i = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.getId(state);
            return i >= 0 && i < ids.length ? ids[i] : NO_ID;
        }

        /**
         * The chunk layer the pack draws this block state in when it is not the state's own (block.properties
         * {@code layer.*}): one of the LAYER_* codes, or 0 for none. Only states the pack moves are listed.
         */
        public int layer(net.minecraft.world.level.block.state.BlockState state) {
            byte[] l = layers;
            if (l == null) {
                return 0;
            }
            int i = net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY.getId(state);
            return i >= 0 && i < l.length ? l[i] : 0;
        }
    }

    /** {@link TerrainVertex#attributes} of a full (not packed) terrain vertex. */
    public static final int FULL = -1;
    /**
     * {@link TerrainVertex#attributes} bits: the pack's programs declare mc_midTexCoord, at_tangent, at_midBlock (or the
     * pack moves blocks between layers), or read the pack's vertex colour. {@link #EXT_ENTITY} (it also marks a draw with
     * pack data), UV2 and Normal are always in the stream.
     */
    public static final int ATTR_MID_TEX = 1, ATTR_TANGENT = 2, ATTR_MID_BLOCK = 4, ATTR_COLOR = 8;
    /** {@link TerrainVertex#attributes}: per layer sets follow the union in bits 4 to 19 ({@link #layered}). */
    public static final int ATTR_LAYERED = 1 << 20;

    /**
     * {@link TerrainVertex#attributes} with a set per chunk layer: {@code perLayer[code]} for the {@code LAYER_*} codes
     * 1 to 4 ({@code perLayer[0]} unused); the union of all of them serves every other layer.
     */
    public static int layered(int[] perLayer) {
        int union = 0;
        int out = ATTR_LAYERED;
        for (int code = LAYER_SOLID; code <= LAYER_TRANSLUCENT; code++) {
            int m = perLayer[code] & 15;
            union |= m;
            out |= m << 4 * code;
        }
        return out | union;
    }

    /** Layer codes of {@link TerrainVertex#layer}. */
    public static final int LAYER_SOLID = 1, LAYER_CUTOUT_MIPPED = 2, LAYER_CUTOUT = 3, LAYER_TRANSLUCENT = 4;

    /** The chunk render type of a layer code, or null. */
    public static net.minecraft.client.renderer.RenderType layerType(int code) {
        return switch (code) {
            case LAYER_SOLID -> net.minecraft.client.renderer.RenderType.solid();
            case LAYER_CUTOUT_MIPPED -> net.minecraft.client.renderer.RenderType.cutoutMipped();
            case LAYER_CUTOUT -> net.minecraft.client.renderer.RenderType.cutout();
            case LAYER_TRANSLUCENT -> net.minecraft.client.renderer.RenderType.translucent();
            default -> null;
        };
    }

    /** Block id of a state no block.properties line names. */
    public static final int NO_ID = -1;
    /** Bytes of the {@code EXT_*} attributes in the pack stream (after its exact UV2 and Normal: 32 per vertex in all). */
    public static final int EXT_STRIDE_BYTES = 24;
    /**
     * Attribute locations of the pack stream, all read as floats (the store binds them only while a pack draws;
     * elsewhere they read as the GL default (0, 0, 0, 1), which {@link #EXT_ENTITY}.y = 0 marks):
     * <ul>
     *   <li>{@link #EXT_ENTITY}: x = block id + 1 (0 for none), y = render type + 2 (2 block, 3 fluid; Iris reports 0 for blocks)</li>
     *   <li>{@link #EXT_MID_TEX}: the quad's mean UV</li>
     *   <li>{@link #EXT_TANGENT}: xyz tangent, w handedness (normalized)</li>
     *   <li>{@link #EXT_MID_BLOCK}: xyz offset to the block centre in 1/64 block, w the block's light emission (0 to
     *       15) plus 16 for a quad the pack draws in another layer (vanilla's copy: the program hides it by moving its
     *       corners onto the block centre) or 32 for the pack's copy in that layer (its base vertex holds the block centre,
     *       so it has no area with vanilla's shaders; the program puts its corners back: centre minus offset)</li>
     *   <li>{@link #EXT_COLOR}: rgb the vertex colour without face shade and without smooth lighting (model colour
     *       times tint, as vanilla writes it with brightness 1), a the smooth lighting (ambient occlusion) alone
     *       (normalized, 1 for flat lit faces and fluids)</li>
     * </ul>
     * A program declares them with these explicit locations.
     */
    public static final int EXT_ENTITY = 9;
    public static final int EXT_MID_TEX = 10;
    public static final int EXT_TANGENT = 11;
    public static final int EXT_MID_BLOCK = 12;
    public static final int EXT_COLOR = 13;

    private static volatile TerrainVertex terrainVertex;

    /** Sets (null: none) the selected pack's extra vertex data; the caller rebuilds every section afterwards. */
    public static void setTerrainVertex(TerrainVertex v) {
        terrainVertex = v;
    }

    /** The selected pack's extra vertex data, or null. Any thread. */
    public static TerrainVertex terrainVertex() {
        return terrainVertex;
    }
}
