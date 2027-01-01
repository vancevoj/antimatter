package ee.vance.antimatter.replay;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexFormat;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.replay.BufferBuilderAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Replay engine v0: automatic retained-mode rendering for block entity renderers, no per-mod code.
 *
 * <p>Per block entity, at the vanilla dispatch boundary (which Sodium's loop also calls):
 * <ol>
 * <li><b>Prove.</b> Capture the renderer's output in block-entity-local space into a private recorder, several frames
 * apart (different partial ticks, at least one game tick), with sentinels on every hidden input we can observe.
 * Equal bytes and no disqualifying sentinel: the block entity is static for its key (block state, packed light, light
 * at any other position it read, no crosshair focus nearby).</li>
 * <li><b>Replay.</b> Skip the renderer. Opaque runs in vanilla's fixed sheets live in per-section GPU buffers drawn at
 * the exact point vanilla flushes those sheets; any other run is copied into the real buffer in the original
 * getBuffer order.</li>
 * <li><b>Keep proving.</b> Exact triggers (data packets, block events, block and state changes, setChanged, removal,
 * reloads) invalidate at once; a rotating sample is re-rendered every frame and compared. A type that fails without a
 * trigger is dynamic for the session.</li>
 * </ol>
 * Anything uncertain runs the renderer as usual. Render thread only.
 */
public final class Replay {
    private static final int IMMEDIATE = 0;
    private static final int CAPTURE = 1;
    private static final int REPLAY = 2;

    /** Runtime switch for the command and the bench; the feature switch decides whether the mixins exist at all. */
    public static volatile boolean runtimeOn = true;

    private static boolean active;
    private static boolean wasActive;
    private static boolean inPass;
    private static boolean irisBlocked;
    private static long frame;
    private static int generation = 1;
    private static ClientLevel level;
    private static double camX;
    private static double camY;
    private static double camZ;
    private static long focus = Long.MIN_VALUE;
    private static Vec3 camPos = Vec3.ZERO;
    private static MultiBufferSource.BufferSource mainSource;
    private static int captureBudget;
    private static int verifyBudget;
    private static long gameTime;
    private static int cachedCount;
    private static boolean selfTested;
    private static long lastBeginNs;
    private static double frameMsEma = 16.7;
    /** Frames between re-checks of one cached block entity, from replay.verifyMs and the measured frame time. */
    private static int verifyPeriod = 30;

    private static Recorder recorder = new Recorder();
    private static final SplittableRandom RANDOM = new SplittableRandom(0x5EED);
    private static final Long2ObjectOpenHashMap<Entry> BY_POS = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<ReferenceArrayList<Entry>> DEPS = new Long2ObjectOpenHashMap<>();
    private static final Long2ObjectOpenHashMap<Section> SECTIONS = new Long2ObjectOpenHashMap<>();
    private static final ArrayList<Section> TOUCHED = new ArrayList<>();
    private static final ReferenceOpenHashSet<Section> DIRTY = new ReferenceOpenHashSet<>();
    private static final Map<TypeInfo, ArrayList<Object>> GROUPS = new IdentityHashMap<>();
    private static final Matrix4f MV = new Matrix4f();

    // Pending capture handed from decide() to dispatch() after the real render ran.
    private static Entry pendingEntry;
    private static int pendingLight;
    private static float curTx;
    private static float curTy;
    private static float curTz;
    private static float pendingTx;
    private static float pendingTy;
    private static float pendingTz;
    private static int lastBits;

    // Stats.
    static long statCaptures;
    static long statVerifies;
    static long statVerifyFails;
    static long statFpChecks;
    static long statFpCaught;
    static long statPoseFails;
    static long statKeyedChecks;
    static long statKeyedChanges;
    static long statKeyedChurn;
    static long statTriggers;
    static long statRebuilds;
    static long statRebuildBytes;
    static int frameReplayed;
    static int frameGeneric;
    static int frameFast;
    static int frameImmediate;
    static int frameDraws;
    static double frameSavedNs;
    static long frameAnchorNs;
    static long frameVerifyNs;
    static long frameCopyNs;
    static double emaCopyMs;
    static double emaVerifyMs;
    static double emaReplayed;
    static double emaImmediate;
    static double emaDraws;
    static double emaSkippedMs;
    static double emaAnchorMs;
    /** Timestamps for the bench's split of the block entity pass (loop, our draws, vanilla's sheet flush). */
    public static long anchorEnterNs;
    public static long anchorExitNs;
    private static int errorsLogged;

    private Replay() {
    }

    // ------------------------------------------------------------------ frame lifecycle

    /** LevelRenderer.renderLevel HEAD. */
    public static void beginFrame(Camera camera) {
        try {
            if (inPass && !TOUCHED.isEmpty()) {
                // The anchor never ran last frame: those block entities were not drawn. Never risk that twice.
                TOUCHED.forEach(Section::clearRequests);
                TOUCHED.clear();
                Guard.disable(Feature.REPLAY_BE, "the draw anchor did not run (another mod reshaped LevelRenderer.renderLevel)");
            }
            boolean want = Feature.REPLAY_BE.on() && runtimeOn;
            irisBlocked = want && IrisCompat.shaderPackInUse();
            if (irisBlocked) {
                want = false;
            }
            Minecraft mc = Minecraft.getInstance();
            if (want != wasActive || mc.level != level) {
                clearAll();
                level = mc.level;
            }
            wasActive = want;
            active = want && level != null;
            inPass = active;
            emaReplayed = emaReplayed * 0.9 + frameReplayed * 0.1;
            emaImmediate = emaImmediate * 0.9 + frameImmediate * 0.1;
            emaDraws = emaDraws * 0.9 + frameDraws * 0.1;
            emaSkippedMs = emaSkippedMs * 0.9 + frameSavedNs / 1e6 * 0.1;
            emaCopyMs = emaCopyMs * 0.9 + frameCopyNs / 1e6 * 0.1;
            frameCopyNs = 0;
            emaAnchorMs = emaAnchorMs * 0.9 + frameAnchorNs / 1e6 * 0.1;
            emaVerifyMs = emaVerifyMs * 0.9 + frameVerifyNs / 1e6 * 0.1;
            frameVerifyNs = 0;
            frameReplayed = 0;
            frameGeneric = 0;
            frameFast = 0;
            frameImmediate = 0;
            frameDraws = 0;
            frameSavedNs = 0;
            frameAnchorNs = 0;
            if (!active) {
                return;
            }
            if (!selfTested && mc.player != null) {
                selfTested = true;
                if (!selfTest(mc, camera)) {
                    active = false;
                    inPass = false;
                    return;
                }
            }
            frame++;
            Vec3 p = camera.getPosition();
            camPos = p;
            camX = p.x;
            camY = p.y;
            camZ = p.z;
            mainSource = mc.renderBuffers().bufferSource();
            HitResult hit = mc.hitResult;
            focus = hit instanceof BlockHitResult b && hit.getType() == HitResult.Type.BLOCK ? b.getBlockPos().asLong() : Long.MIN_VALUE;
            captureBudget = Config.replayCaptureBudget;
            long now = System.nanoTime();
            if (lastBeginNs != 0) {
                frameMsEma = frameMsEma * 0.9 + Math.min(250.0, (now - lastBeginNs) / 1e6) * 0.1;
            }
            lastBeginNs = now;
            // At least 8 frames: at low frame rates a pure time period would re-render a large share of the cache
            // every frame. Field changes no longer depend on this period (state fingerprint, same frame).
            verifyPeriod = (int) Math.max(8, Math.min(600, Math.round(Config.replayVerifyMs / Math.max(1.0, frameMsEma))));
            verifyBudget = 16 + cachedCount / verifyPeriod;
            gameTime = level.getGameTime();
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
            active = false;
            inPass = false;
        }
    }

    /** NeoForge AFTER_BLOCK_ENTITIES stage: draws only if the mixin anchor did not run this frame. */
    public static void anchorFallback() {
        if (inPass) {
            anchor();
        }
    }

    /** Right before vanilla flushes the fixed block entity sheets (after both block entity loops). */
    public static void anchor() {
        anchorEnterNs = System.nanoTime();
        anchorExitNs = anchorEnterNs;
        if (!inPass) {
            return;
        }
        inPass = false;
        long t0 = System.nanoTime();
        try {
            if (!TOUCHED.isEmpty()) {
                draw();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
        } finally {
            for (Section s : TOUCHED) {
                s.clearRequests();
            }
            TOUCHED.clear();
        }
        try {
            rebuildDirty();
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
        }
        anchorExitNs = System.nanoTime();
        frameAnchorNs = anchorExitNs - t0;
    }

    /**
     * Behavioural self-test, once per session on the first frame with a player: every non-GL sentinel must report
     * while a capture is open. Catches hooks another transformer removed after our structural check.
     */
    private static boolean selfTest(Minecraft mc, Camera camera) {
        List<String> failed = new ArrayList<>();
        BlockPos here = mc.player.blockPosition();
        probe(failed, "camera", Taint.CAMERA, camera::getPosition);
        probe(failed, "camera entity", Taint.CAMERA, mc::getCameraEntity);
        probe(failed, "camera type", Taint.CAMERA, () -> mc.options.getCameraType());
        probe(failed, "view matrix", Taint.CAMERA, RenderSystem::getModelViewMatrix);
        probe(failed, "entity position", Taint.ENTITY, () -> mc.player.getX());
        probe(failed, "held item", Taint.ENTITY, () -> mc.player.getMainHandItem());
        probe(failed, "sneak", Taint.ENTITY, () -> mc.player.isShiftKeyDown());
        probe(failed, "crouch", Taint.ENTITY, () -> mc.player.isCrouching());
        probe(failed, "item use", Taint.ENTITY, () -> mc.player.isUsingItem());
        probe(failed, "spyglass", Taint.ENTITY, () -> mc.player.isScoping());
        probe(failed, "block hit", Taint.HIT, () -> BlockHitResult.miss(Vec3.ZERO, net.minecraft.core.Direction.UP, here).getBlockPos());
        probe(failed, "hit location", Taint.HIT_LOCATION, () -> BlockHitResult.miss(Vec3.ZERO, net.minecraft.core.Direction.UP, here).getLocation());
        probe(failed, "game time", Taint.TIME, () -> mc.level.getGameTime());
        probe(failed, "millis", Taint.TIME, net.minecraft.Util::getMillis);
        probe(failed, "glfw time", Taint.TIME, com.mojang.blaze3d.Blaze3D::getTime);
        probe(failed, "frame timer", Taint.TIME, () -> mc.getTimer().getGameTimeDeltaPartialTick(false));
        probe(failed, "key state", Taint.INPUT, () -> mc.options.keyShift.isDown());
        probe(failed, "plain key state", Taint.INPUT, () -> mc.options.keyJump.isDown());
        probe(failed, "modifier keys", Taint.INPUT, net.minecraft.client.gui.screens.Screen::hasShiftDown);
        probe(failed, "entity query", Taint.ENTITY, () -> mc.level.getEntities((net.minecraft.world.entity.Entity) null,
                new net.minecraft.world.phys.AABB(here), x -> false));
        try (com.mojang.blaze3d.vertex.ByteBufferBuilder bytes = new com.mojang.blaze3d.vertex.ByteBufferBuilder(256)) {
            // A complete POSITION vertex into a private builder: exercises the write sentinel without touching any
            // buffer the game or another mod owns.
            BufferBuilder foreign = new BufferBuilder(bytes, VertexFormat.Mode.QUADS, com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION);
            probe(failed, "foreign buffer write", Taint.FOREIGN_BUFFER, () -> foreign.addVertex(0f, 0f, 0f));
        }
        // The recorder's own writes must not count as foreign.
        Taint.begin(Long.MIN_VALUE);
        try {
            recorder.begin();
            recorder.getBuffer(RenderType.solid()).addVertex(0f, 0f, 0f).setColor(-1).setUv(0f, 0f).setLight(0).setNormal(0f, 1f, 0f);
            recorder.finish(false);
        } finally {
            Taint.end();
        }
        if ((Taint.bits & Taint.FOREIGN_BUFFER) != 0) {
            failed.add("recorder writes flagged as foreign");
        }
        // World reads are recorded, not flagged.
        Taint.begin(Long.MIN_VALUE);
        try {
            mc.level.getBlockState(here);
            LevelRenderer.getLightColor(mc.level, here);
        } finally {
            Taint.end();
        }
        if (Taint.READS.isEmpty()) {
            failed.add("block reads");
        }
        if (Taint.LIGHT_READS.isEmpty()) {
            failed.add("light reads");
        }
        if (failed.isEmpty()) {
            Log.info("Replay self-test passed (" + HookCheck.summary() + ")");
            return true;
        }
        Guard.disable(Feature.REPLAY_BE, "self-test: these sentinels did not report: " + String.join(", ", failed));
        return false;
    }

    private static void probe(List<String> failed, String name, int bit, java.util.function.Supplier<?> call) {
        Taint.begin(Long.MIN_VALUE);
        try {
            call.get();
        } catch (Throwable t) {
            failed.add(name + " (" + t + ")");
            return;
        } finally {
            Taint.end();
        }
        if ((Taint.bits & bit) == 0) {
            failed.add(name);
        }
    }

    // ------------------------------------------------------------------ dispatch

    /**
     * Wraps the renderer call inside BlockEntityRenderDispatcher.render, after its own visibility checks.
     * {@code original} is the vanilla call; exceptions from it propagate exactly as in vanilla.
     */
    @SuppressWarnings("unchecked")
    /** The tap's cheap exit: outside a replay pass the block entity renders the normal way, nothing allocated. */
    public static boolean passThrough() {
        if (inPass) {
            return false;
        }
        frameImmediate++;
        return true;
    }

    public static void dispatch(BlockEntity be, BlockEntityRenderer<?> renderer, float pt, PoseStack pose, MultiBufferSource src,
                                Runnable original) {
        dispatchTimed(be, renderer, pt, pose, src, original);
    }

    private static int dispatchDepth;

    /** Timing bracket around the whole dispatcher call (outermost only; renderers may render other block entities). */
    public static void enterDispatch() {
        dispatchDepth++;
    }

    public static void exitDispatch() {
        if (dispatchDepth > 0) --dispatchDepth;
    }

    /**
     * The Sodium-path early-out (and vanilla's, for block entities the section fast pass did not take). True means
     * handled: the block entity is requested for its section draw, or its renderer's distance check says vanilla
     * would not draw it either. Everything here is a field read or a compare except the per-section light layer
     * refresh (once per section per frame) and the renderer's own distance check.
     */
    public static boolean fastHead(BlockEntity be, PoseStack pose, MultiBufferSource src) {
        if (!inPass || src != mainSource) {
            return false;
        }
        fastCopying = false;
        try {
            return fastHeadChecked(be, pose);
        } catch (Throwable t) {
            // Runs at the head of BlockEntityRenderDispatcher.render, outside every other guard: never let it escape.
            Guard.fail(Feature.REPLAY_BE, t);
            inPass = false;
            // Once the copy started, part of the block entity is already in the frame: do not draw it twice.
            return fastCopying;
        }
    }

    private static boolean fastCopying;

    @SuppressWarnings("unchecked")
    private static boolean fastHeadChecked(BlockEntity be, PoseStack pose) {
        Object held = ((ReplayHolder) be).antimatter$replay();
        if (!(held instanceof Entry e) || e.state != Entry.CACHED || e.generation != generation || e.renderer == null || e.profile.dynamic
                || frame >= e.nextVerifyFrame || frame == auditFrame || ((frame + e.fpPhase) & FP_SAMPLE_MASK) == 0 || (e.stream.anyT2 && !e.inBatch())) {
            return false;
        }
        if (be.getBlockState() != e.keyState || be.getLevel() != level || !lightUnchanged(e, level) || !tickClean(e, be)
                || (e.keyReads != null && !keyReadsUnchanged(e))) {
            return false;
        }
        Matrix4f m = pose.last().pose();
        BlockPos bp = be.getBlockPos();
        if ((m.properties() & Matrix4fc.PROPERTY_TRANSLATION) == 0
                || m.m30() != (float) (bp.getX() - camX) || m.m31() != (float) (bp.getY() - camY) || m.m32() != (float) (bp.getZ() - camZ)) {
            return false;
        }
        if (focus != Long.MIN_VALUE && near(e.pos, focus)) {
            return false;
        }
        if (!((BlockEntityRenderer<BlockEntity>) e.renderer).shouldRender(be, camPos)) {
            return true; // vanilla's dispatcher would not draw it either
        }
        // Section draw for order-free runs, CPU copy in place for the rest (same order as the renderer's own calls).
        fastCopying = true;
        if (!replay(e, m, e.profile)) {
            fastCopying = false;
            return false;
        }
        frameFast++;
        return true;
    }

    /** After a ticker run: unchanged fields clear the flag here; any change goes to the slow path, which re-renders. */
    private static boolean tickClean(Entry e, BlockEntity be) {
        if (!e.tickDirty) {
            return true;
        }
        if (StateProbe.firstChange(be, e.fpVals, e.profile.maskFor(be)) >= 0) {
            return false;
        }
        e.tickDirty = false;
        return true;
    }

    /** Bench only: the frame in which every cached entry is re-rendered and compared (no demotion). */
    static long auditFrame = -1;
    static final List<String> AUDIT = new ArrayList<>();

    /** One frame in 16 per entry the state fingerprint is checked even without a ticker run (other mutation paths). */
    static final int FP_SAMPLE_MASK = 15;

    /** The client ticker of this block entity just ran: its state may have moved, check the fingerprint next frame. */
    public static void onTicked(Object entry) {
        if (entry instanceof Entry e) {
            e.tickDirty = true;
        }
    }

    private static void dispatchTimed(BlockEntity be, BlockEntityRenderer<?> renderer, float pt, PoseStack pose, MultiBufferSource src,
                                      Runnable original) {
        if (!inPass) {
            frameImmediate++;
            original.run();
            return;
        }
        int action;
        try {
            action = decide(be, (BlockEntityRenderer<BlockEntity>) renderer, pt, pose, src);
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
            inPass = false;
            action = IMMEDIATE;
        }
        if (action == REPLAY) {
            return;
        }
        frameImmediate++;
        original.run();
        if (action == CAPTURE) {
            try {
                afterCapture(be, (BlockEntityRenderer<BlockEntity>) renderer, pt);
            } catch (Throwable t) {
                Guard.fail(Feature.REPLAY_BE, t);
                inPass = false;
            }
        }
    }

    private static int decide(BlockEntity be, BlockEntityRenderer<BlockEntity> renderer, float pt, PoseStack pose, MultiBufferSource src) {
        if (src != mainSource) {
            return IMMEDIATE; // crumbling wrapper, outline source, someone else's pass
        }
        Level lvl = be.getLevel();
        if (lvl != level) {
            return IMMEDIATE;
        }
        BlockPos bp = be.getBlockPos();
        Matrix4f m = pose.last().pose();
        if ((m.properties() & Matrix4fc.PROPERTY_TRANSLATION) == 0
                || m.m30() != (float) (bp.getX() - camX) || m.m31() != (float) (bp.getY() - camY) || m.m32() != (float) (bp.getZ() - camZ)) {
            return IMMEDIATE; // not the plain world pass (contraption, portal, GUI): leave it alone
        }
        curTx = m.m30();
        curTy = m.m31();
        curTz = m.m32();
        long p = bp.asLong();
        if (focus != Long.MIN_VALUE && near(p, focus)) {
            return IMMEDIATE; // crosshair focus is a hidden input we key on: never cache or replay near it
        }
        Object held = ((ReplayHolder) be).antimatter$replay();
        Entry e = held instanceof Entry x && x.generation == generation && x.state != Entry.REMOVED ? x : null;
        TypeProfile tp = e != null ? e.profile : TypeProfile.of(be.getType());
        if (tp.dynamic) {
            return IMMEDIATE;
        }
        if (e == null) {
            e = entryOf(be, tp);
        }
        if (e.state != Entry.CACHED) {
            int light = LevelRenderer.getLightColor(lvl, bp);
            if (e.state == Entry.DYNAMIC) {
                if (frame < e.retryFrame) {
                    return IMMEDIATE;
                }
                e.state = Entry.PROBING;
                e.stream = null;
                e.strikes = 0;
            }
            return probe(e, light);
        }
        {
            {
                // Field check only when something could have moved the fields: the client ticker ran, the entry is
                // in its 1-in-16 sample frame, or there is no fingerprint yet. Every other change arrives as a trigger.
                boolean fpDue = e.tickDirty || ((frame + e.fpPhase) & FP_SAMPLE_MASK) == 0 || e.fpVals == null;
                e.tickDirty = false;
                int changed = fpDue ? StateProbe.firstChange(be, e.fpVals, tp.maskFor(be)) : -1;
                // Light: skip the lookup while the section's light data layers are the same objects as when we last
                // checked (the client light engine copies a layer before changing it), unless the state moved.
                // A due re-check always looks the light up for real: it is the backstop for light the layer
                // identity cannot see (dynamic light mods hooking getLightColor, a layer changed in place).
                boolean lightSame = changed < 0 && frame < e.nextVerifyFrame && be.getBlockState() == e.keyState && lightUnchanged(e, lvl);
                int light = lightSame ? e.keyLight : LevelRenderer.getLightColor(lvl, bp);
                if (!lightSame) {
                    if (!keyMatches(e, be, lvl, light)) {
                        invalidate(e, true);
                        return probe(e, light);
                    }
                    stampLight(e, lvl);
                }
                if (e.keyReads != null && !keyReadsUnchanged(e)) {
                    // Something the renderer read (player, camera, crosshair, held item, level time) moved:
                    // render it again now; equal output keeps the cache under the new values.
                    statKeyedChecks++;
                    long v0 = System.nanoTime();
                    capture(e, renderer, be, pt, light, false);
                    frameVerifyNs += System.nanoTime() - v0;
                    if (recorder.lastHash != e.stream.hash || (lastBits & Taint.DISQUALIFY) != 0) {
                        statKeyedChanges++;
                        invalidate(e, false);
                        return IMMEDIATE;
                    }
                    e.keyReads = keyReadsNow();
                    e.keyedRate = e.keyedRate * 0.9f + 0.1f;
                    if (e.keyedRate > 0.6f) {
                        // Inputs move on most frames: re-rendering to compare costs more than it saves. Short
                        // fixed cool-down, the player may stand still again soon.
                        e.keyedRate = 0f;
                        uncache(e);
                        e.state = Entry.DYNAMIC;
                        e.stream = null;
                        e.matches = 0;
                        e.retryFrame = frame + 120;
                        statKeyedChurn++;
                        return IMMEDIATE;
                    }
                    return replay(e, m, tp) ? REPLAY : IMMEDIATE;
                } else if (e.keyReads != null) {
                    e.keyedRate *= 0.9f;
                }
                if (changed >= 0) {
                    // The block entity's own state moved since we last rendered it: re-check now, this frame.
                    statFpChecks++;
                    long[] before = e.fpVals == null ? null : e.fpVals.clone();
                    long v0 = System.nanoTime();
                    capture(e, renderer, be, pt, light, false); // also stores the new fingerprint
                    frameVerifyNs += System.nanoTime() - v0;
                    boolean same = recorder.lastHash == e.stream.hash && (lastBits & Taint.DISQUALIFY) == 0;
                    String masked = tp.observe(be, before, e.fpVals, same);
                    if (same && e.keyReads != null) {
                        e.keyReads = keyReadsNow();
                    }
                    if (masked != null) {
                        Log.info("Replay: " + tp.name + " field " + StateProbe.fieldName(be, Integer.parseInt(masked))
                                + " changes without visible effect; it is now covered by periodic re-checks only");
                    }
                    if (!same) {
                        statFpCaught++;
                        invalidate(e, false);
                        return IMMEDIATE;
                    }
                    e.nextVerifyFrame = frame + verifyPeriod;
                } else if (frame == auditFrame) {
                    capture(e, renderer, be, pt, light, false);
                    if (recorder.lastHash != e.stream.hash || (lastBits & Taint.DISQUALIFY) != 0) {
                        if (AUDIT.size() < 40) {
                            AUDIT.add(tp.name + " at " + bp.toShortString() + (e.keyReads != null ? " (keyed)" : "")
                                    + ((lastBits & Taint.DISQUALIFY) != 0 ? " bits " + Taint.names(lastBits) : ""));
                        }
                    }
                } else if (frame >= e.nextVerifyFrame && verifyBudget > 0) {
                    verifyBudget--;
                    statVerifies++;
                    long v0 = System.nanoTime();
                    capture(e, renderer, be, pt, light, false);
                    frameVerifyNs += System.nanoTime() - v0;
                    if (recorder.lastHash != e.stream.hash || (lastBits & Taint.DISQUALIFY) != 0) {
                        statVerifyFails++;
                        tp.verifyFails++;
                        demote(e, "changed without a trigger");
                        if (tp.verifyFails >= 3) {
                            tp.markDynamic("changed without a trigger " + tp.verifyFails + " times");
                        }
                        return IMMEDIATE;
                    }
                    e.nextVerifyFrame = frame + verifyPeriod;
                }
                return replay(e, m, tp) ? REPLAY : IMMEDIATE;
            }
        }
    }

    private static Site.Read[] keyReadsNow() {
        return Taint.KEY_READS.isEmpty() ? null : Taint.KEY_READS.toArray(new Site.Read[0]);
    }

    /** Every keyed read asked again on the current player, camera and crosshair: all equal to what the renderer saw. */
    private static boolean keyReadsUnchanged(Entry e) {
        Minecraft mc = Minecraft.getInstance();
        for (Site.Read r : e.keyReads) {
            if (!r.unchanged(mc)) {
                return false;
            }
        }
        return true;
    }

    /** True while every light layer the entry's key depends on is the same object as at its last full check. */
    private static boolean lightUnchanged(Entry e, Level lvl) {
        Section s = e.section;
        if (!HookCheck.lightShortcut || s == null || !e.lightLocal || e.keySky == null) {
            return false;
        }
        s.refreshLight(lvl, frame);
        return s.skyRef == e.keySky && s.blockRef == e.keyBlock;
    }

    private static void stampLight(Entry e, Level lvl) {
        Section s = e.section;
        if (s == null) {
            return;
        }
        s.refreshLight(lvl, frame);
        e.keySky = s.skyRef;
        e.keyBlock = s.blockRef;
    }

    /**
     * Section fast pass, vanilla loop only: called with a visible section's block entity list before vanilla iterates
     * it. Members that are cached, in the section buffer, CPU-copy free, not due for a re-check, with unchanged state,
     * light layers and fingerprint, not being broken, without custom outlines and inside their renderer's view
     * distance are requested in bulk and left out of the list, so vanilla's per-block-entity work (frustum box,
     * pose push, dispatcher, our tap) never runs for them. Everything else goes through the normal per-block-entity
     * path in the original order. Frustum culling per block entity is skipped: an off-screen member is clipped by the
     * GPU, so nothing visible changes.
     */
    public static List<BlockEntity> fastPass(List<BlockEntity> list, it.unimi.dsi.fastutil.longs.Long2ObjectMap<?> destruction) {
        if (!inPass || list.isEmpty()) {
            return list;
        }
        try {
            ArrayList<BlockEntity> slow = null;
            int n = list.size();
            for (int i = 0; i < n; i++) {
                BlockEntity be = list.get(i);
                if (fast(be, destruction)) {
                    if (slow == null) {
                        // First fast member: everything before it was slow and keeps its order.
                        slow = new ArrayList<>(n);
                        for (int j = 0; j < i; j++) {
                            slow.add(list.get(j));
                        }
                    }
                    continue;
                }
                if (slow != null) {
                    slow.add(be);
                }
            }
            return slow == null ? list : slow;
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
            inPass = false;
            return list;
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean fast(BlockEntity be, it.unimi.dsi.fastutil.longs.Long2ObjectMap<?> destruction) {
        Object held = ((ReplayHolder) be).antimatter$replay();
        if (!(held instanceof Entry e) || e.generation != generation || e.state != Entry.CACHED || e.renderer == null || e.profile.dynamic
                || e.keyReads != null
                || ((frame + e.fpPhase) & FP_SAMPLE_MASK) == 0 || !e.stream.allT2 || !e.inBatch() || frame >= e.nextVerifyFrame || frame == auditFrame) {
            return false;
        }
        if (be.getLevel() != level || (focus != Long.MIN_VALUE && near(e.pos, focus)) || be.getBlockState() != e.keyState
                || !lightUnchanged(e, level) || destruction.containsKey(e.pos) || !tickClean(e, be)) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (be.antimatter$hasCustomOutlineRendering(mc.player) || !((BlockEntityRenderer<BlockEntity>) e.renderer).shouldRender(be, camPos)) {
            return false;
        }
        Section sec = e.section;
        sec.request(e.slot);
        if (sec.touchedFrame != frame) {
            sec.touchedFrame = frame;
            TOUCHED.add(sec);
        }
        frameFast++;
        frameReplayed++;
        frameSavedNs += e.profile.berNs;
        return true;
    }

    private static int probe(Entry e, int light) {
        if (captureBudget <= 0 || e.lastCaptureFrame == frame) {
            return IMMEDIATE;
        }
        if (e.stream != null && e.matches >= 1 && !spanned(e)) {
            return IMMEDIATE; // two equal captures already; the third must come from a later game tick
        }
        captureBudget--;
        pendingEntry = e;
        pendingLight = light;
        pendingTx = curTx;
        pendingTy = curTy;
        pendingTz = curTz;
        return CAPTURE;
    }

    private static void afterCapture(BlockEntity be, BlockEntityRenderer<BlockEntity> renderer, float pt) {
        Entry e = pendingEntry;
        pendingEntry = null;
        if (e == null || e.be != be) {
            return;
        }
        int light = pendingLight;
        TypeProfile tp = e.profile;
        statCaptures++;
        tp.captures++;
        e.lastCaptureFrame = frame;
        Stream s = capture(e, renderer, be, pt, light, true);
        int bits = lastBits;
        if (s == null || (bits & Taint.DISQUALIFY) != 0) {
            tp.tainted++;
            tp.taintBits |= bits;
            makeDynamic(e);
            if (tp.cachedEver == 0 && tp.tainted >= 64 && tp.tainted == tp.captures) {
                tp.markDynamic("reads " + Taint.names(tp.taintBits & Taint.DISQUALIFY));
            }
            return;
        }
        long[] lightPos = Taint.LIGHT_READS.isEmpty() ? null : Taint.LIGHT_READS.toLongArray();
        long[] reads = Taint.READS.isEmpty() ? null : Taint.READS.toLongArray();
        Site.Read[] keyReads = keyReadsNow();
        // Pose proof: the same render with the real camera-relative pose must equal the local stream moved by that
        // translation. A renderer that reads its own matrix (to face the camera, to pick a level of detail) fails here.
        long[] localFp = e.fpVals == null ? null : e.fpVals.clone();
        Stream world = captureWithPose(e, renderer, be, pt, light, pendingTx, pendingTy, pendingTz);
        e.fpVals = localFp;
        if (world == null || !poseEquivalent(s, world, pendingTx, pendingTy, pendingTz)) {
            tp.tainted++;
            tp.taintBits |= Taint.POSE;
            statPoseFails++;
            makeDynamic(e);
            if (tp.cachedEver == 0 && tp.tainted >= 64 && tp.tainted == tp.captures) {
                tp.markDynamic("reads pose");
            }
            return;
        }
        String bad = unreplayable(s);
        if (bad != null) {
            tp.tainted++;
            makeDynamic(e);
            if (tp.cachedEver == 0 && tp.tainted >= 64 && tp.tainted == tp.captures) {
                tp.markDynamic(bad);
            }
            return;
        }
        int[] lightVal = lightValues(be.getLevel(), lightPos);
        if (e.stream != null && e.stream.hash == s.hash && e.keyState == be.getBlockState() && e.keyLight == light
                && java.util.Arrays.equals(e.lightPos, lightPos) && java.util.Arrays.equals(e.lightVal, lightVal)) {
            e.matches++;
            e.keyReads = keyReads; // the latest values read; equal output across captures shows they did not matter so far
            e.ptMin = Math.min(e.ptMin, pt);
            e.ptMax = Math.max(e.ptMax, pt);
            if (e.matches >= 2 && spanned(e)) {
                cache(e);
            }
            return;
        }
        if (e.stream != null) {
            e.strikes++;
            tp.strikes++;
        }
        e.stream = s;
        e.matches = 0;
        e.firstFrame = frame;
        e.firstGameTime = gameTime;
        e.ptMin = pt;
        e.ptMax = pt;
        e.keyState = be.getBlockState();
        e.keyLight = light;
        e.lightPos = lightPos;
        e.lightVal = lightVal;
        e.reads = reads;
        e.keyReads = keyReads;
        e.renderer = renderer;
        e.lightLocal = lightLocal(e.pos, lightPos);
        e.keySky = null;
        if (e.strikes >= 3) {
            makeDynamic(e);
            if (tp.cachedEver == 0 && tp.strikes >= 64) {
                tp.markDynamic("output changes every frame");
            }
        }
    }

    /**
     * The proof must span a game tick (client tickers, tick-driven animation), so the partial tick has also wrapped.
     * In a frozen world (tick freeze) nothing advances; 30 frames stand in for the tick.
     */
    /** All extra light positions lie in the entry's own section, so that section's layers cover the whole key. */
    private static boolean lightLocal(long pos, long[] lightPos) {
        if (lightPos == null) {
            return true;
        }
        long own = SectionPos.blockToSection(pos);
        for (long p : lightPos) {
            if (SectionPos.blockToSection(p) != own) {
                return false;
            }
        }
        return true;
    }

    private static boolean spanned(Entry e) {
        return gameTime != e.firstGameTime || frame - e.firstFrame >= 30;
    }

    /**
     * Our extra renders (captures, re-checks) must not change what the game's own render sees later. A renderer that
     * changes its block entity's state while rendering would drift away from vanilla because we render it more often,
     * so such a type is left alone for the session after it does so twice.
     */
    private static void checkRenderPurity(Entry e, BlockEntity be, long[] before) {
        long[] after = StateProbe.read(be, null);
        if (before != null && !java.util.Arrays.equals(before, after)) {
            TypeProfile tp = e.profile;
            if (++tp.impureRenders >= 2) {
                tp.markDynamic("changes its own state while rendering");
            }
        }
    }

    private static Stream capture(Entry e, BlockEntityRenderer<BlockEntity> renderer, BlockEntity be, float pt, int light, boolean keep) {
        long[] before = StateProbe.read(be, null);
        recorder.begin();
        PoseStack ps = new PoseStack();
        Taint.begin(e.pos);
        long t0 = System.nanoTime();
        try {
            renderer.render(be, pt, ps, recorder, light, OverlayTexture.NO_OVERLAY);
        } catch (Throwable t) {
            Taint.mark(Taint.ERROR);
            if (errorsLogged++ < 5) {
                Log.warn("Replay: " + e.profile.name + " threw while recording (it stays on the normal path): " + t);
            }
        } finally {
            Taint.end();
        }
        e.profile.sampleCost(System.nanoTime() - t0);
        checkRenderPurity(e, be, before);
        e.fpVals = StateProbe.read(be, e.fpVals);
        Stream s = recorder.finish(keep);
        lastBits = Taint.bits;
        return s;
    }

    private static Stream captureWithPose(Entry e, BlockEntityRenderer<BlockEntity> renderer, BlockEntity be, float pt, int light,
                                          float tx, float ty, float tz) {
        long[] before = StateProbe.read(be, null);
        recorder.begin();
        PoseStack ps = new PoseStack();
        ps.translate(tx, ty, tz);
        Taint.begin(e.pos);
        try {
            renderer.render(be, pt, ps, recorder, light, OverlayTexture.NO_OVERLAY);
        } catch (Throwable t) {
            Taint.mark(Taint.ERROR);
        } finally {
            Taint.end();
        }
        checkRenderPurity(e, be, before);
        Stream s = recorder.finish(true);
        return (Taint.bits & Taint.DISQUALIFY) != 0 ? null : s;
    }

    /** Same buffers, same order, same bytes except positions, which match local + t within 1 mm. */
    private static boolean poseEquivalent(Stream local, Stream world, float tx, float ty, float tz) {
        if (local.types.length != world.types.length || !java.util.Arrays.equals(local.segType, world.segType)
                || !java.util.Arrays.equals(local.segStart, world.segStart) || !java.util.Arrays.equals(local.counts, world.counts)) {
            return false;
        }
        for (int t = 0; t < local.types.length; t++) {
            if (local.types[t] != world.types[t]) {
                return false;
            }
            int stride = local.types[t].stride;
            long a = local.address + local.offsets[t];
            long b = world.address + world.offsets[t];
            for (int v = 0; v < local.counts[t]; v++, a += stride, b += stride) {
                if (Math.abs(MemoryUtil.memGetFloat(a) + tx - MemoryUtil.memGetFloat(b)) > 1e-3f
                        || Math.abs(MemoryUtil.memGetFloat(a + 4) + ty - MemoryUtil.memGetFloat(b + 4)) > 1e-3f
                        || Math.abs(MemoryUtil.memGetFloat(a + 8) + tz - MemoryUtil.memGetFloat(b + 8)) > 1e-3f) {
                    return false;
                }
                for (int k = 12; k < stride; k++) {
                    if (MemoryUtil.memGetByte(a + k) != MemoryUtil.memGetByte(b + k)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static String unreplayable(Stream s) {
        for (int i = 0; i < s.types.length; i++) {
            if (s.counts[i] == 0) {
                continue;
            }
            TypeInfo t = s.types[i];
            if (!t.replayable) {
                return "unsupported vertex mode";
            }
            if (s.counts[i] % t.type.mode().primitiveLength != 0) {
                return "partial primitive";
            }
        }
        for (int i = 0; i < s.segType.length; i++) {
            if (!s.types[s.segType[i]].replayable) {
                return "unsupported vertex mode";
            }
        }
        for (int i = 0; i < s.types.length; i++) {
            if (s.counts[i] > 0 && !s.t2[i] && !s.types[i].genericOk) {
                return "vertex format with elements we cannot re-emit";
            }
        }
        return null;
    }

    private static boolean keyMatches(Entry e, BlockEntity be, Level lvl, int light) {
        if (be.getBlockState() != e.keyState || light != e.keyLight) {
            return false;
        }
        long[] lp = e.lightPos;
        if (lp != null) {
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            for (int i = 0; i < lp.length; i++) {
                if (LevelRenderer.getLightColor(lvl, mp.set(lp[i])) != e.lightVal[i]) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int[] lightValues(Level lvl, long[] pos) {
        if (pos == null) {
            return null;
        }
        int[] v = new int[pos.length];
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int i = 0; i < pos.length; i++) {
            v[i] = LevelRenderer.getLightColor(lvl, mp.set(pos[i]));
        }
        return v;
    }

    private static boolean near(long a, long b) {
        return Math.abs(BlockPos.getX(a) - BlockPos.getX(b)) <= 1 && Math.abs(BlockPos.getY(a) - BlockPos.getY(b)) <= 1
                && Math.abs(BlockPos.getZ(a) - BlockPos.getZ(b)) <= 1;
    }

    // ------------------------------------------------------------------ replay paths

    private static boolean replay(Entry e, Matrix4f pose, TypeProfile tp) {
        Stream s = e.stream;
        boolean inBatch = e.inBatch();
        float tx = pose.m30();
        float ty = pose.m31();
        float tz = pose.m32();
        boolean usedT1 = false;
        long c0 = System.nanoTime();
        for (int i = 0; i < s.segType.length; i++) {
            int t = s.segType[i];
            TypeInfo info = s.types[t];
            if (inBatch && s.t2[t]) {
                continue;
            }
            VertexConsumer vc = mainSource.getBuffer(info.type);
            int start = s.segStart[i];
            int end = s.segEnd[i];
            if (end > start) {
                if (vc.getClass() == BufferBuilder.class) {
                    splice((BufferBuilder) vc, s, t, start, end, tx, ty, tz);
                } else {
                    emitGeneric(vc, s, t, start, end, tx, ty, tz); // a batching mod handed out its own consumer
                    frameGeneric++;
                }
                usedT1 = true;
            }
        }
        if (usedT1) {
            frameCopyNs += System.nanoTime() - c0;
        }
        if (inBatch) {
            Section sec = e.section;
            sec.request(e.slot);
            if (sec.touchedFrame != frame) {
                sec.touchedFrame = frame;
                TOUCHED.add(sec);
            }
        }
        frameReplayed++;
        frameSavedNs += tp.berNs;
        return true;
    }

    private static void splice(BufferBuilder bb, Stream s, int t, int start, int end, float tx, float ty, float tz) {
        BufferBuilderAccess acc = (BufferBuilderAccess) bb;
        int stride = s.types[t].stride;
        long src = s.address + s.offsets[t] + (long) start * stride;
        for (int v = start; v < end; v++) {
            long dst = acc.antimatter$beginVertex();
            MemoryUtil.memCopy(src, dst, stride);
            MemoryUtil.memPutFloat(dst, MemoryUtil.memGetFloat(src) + tx);
            MemoryUtil.memPutFloat(dst + 4, MemoryUtil.memGetFloat(src + 4) + ty);
            MemoryUtil.memPutFloat(dst + 8, MemoryUtil.memGetFloat(src + 8) + tz);
            acc.antimatter$setElementsToFill(0);
            src += stride;
        }
    }

    /** Re-emit recorded vertices through the plain VertexConsumer calls, bit-exact for vanilla's elements. */
    private static void emitGeneric(VertexConsumer vc, Stream s, int t, int start, int end, float tx, float ty, float tz) {
        TypeInfo ti = s.types[t];
        int stride = ti.stride;
        long a = s.address + s.offsets[t] + (long) start * stride;
        for (int v = start; v < end; v++, a += stride) {
            vc.addVertex(MemoryUtil.memGetFloat(a) + tx, MemoryUtil.memGetFloat(a + 4) + ty, MemoryUtil.memGetFloat(a + 8) + tz);
            if (ti.offColor >= 0) {
                long c = a + ti.offColor;
                vc.setColor(MemoryUtil.memGetByte(c) & 255, MemoryUtil.memGetByte(c + 1) & 255, MemoryUtil.memGetByte(c + 2) & 255,
                        MemoryUtil.memGetByte(c + 3) & 255);
            }
            if (ti.offUv0 >= 0) {
                vc.setUv(MemoryUtil.memGetFloat(a + ti.offUv0), MemoryUtil.memGetFloat(a + ti.offUv0 + 4));
            }
            if (ti.offUv1 >= 0) {
                vc.setUv1(MemoryUtil.memGetShort(a + ti.offUv1), MemoryUtil.memGetShort(a + ti.offUv1 + 2));
            }
            if (ti.offUv2 >= 0) {
                vc.setUv2(MemoryUtil.memGetShort(a + ti.offUv2), MemoryUtil.memGetShort(a + ti.offUv2 + 2));
            }
            if (ti.offNormal >= 0) {
                long n = a + ti.offNormal;
                vc.setNormal(unpackNormal(MemoryUtil.memGetByte(n)), unpackNormal(MemoryUtil.memGetByte(n + 1)), unpackNormal(MemoryUtil.memGetByte(n + 2)));
            }
        }
    }

    /** A float that BufferBuilder's (int)(f * 127) packs back to exactly this byte. */
    private static float unpackNormal(byte b) {
        return b >= 0 ? Math.min(1f, (b + 0.5f) / 127f) : Math.max(-1f, (b - 0.5f) / 127f);
    }

    private static void draw() {
        ee.vance.antimatter.terrain.DistantSurface.interrupt();
        GROUPS.clear();
        for (Section s : TOUCHED) {
            for (Section.Batch b : s.batches) {
                GROUPS.computeIfAbsent(b.type, k -> new ArrayList<>()).add(s);
                GROUPS.get(b.type).add(b);
            }
        }
        Minecraft mc = Minecraft.getInstance();
        Matrix4f proj = RenderSystem.getProjectionMatrix();
        // a shader pack host gets the block entity program and each run's tag (blockEntityId) before its draw
        ee.vance.antimatter.api.ShaderBridge.Host host = ee.vance.antimatter.api.ShaderBridge.packActive() ? ee.vance.antimatter.api.ShaderBridge.host() : null;
        if (host != null) {
            host.blockEntityPass(true);
        }
        try {
            drawGroups(mc, proj, host);
        } finally {
            if (host != null) {
                host.blockEntityPass(false);
            }
        }
    }

    private static void drawGroups(Minecraft mc, Matrix4f proj, ee.vance.antimatter.api.ShaderBridge.Host host) {
        for (Map.Entry<TypeInfo, ArrayList<Object>> g : GROUPS.entrySet()) {
            RenderType rt = g.getKey().type;
            VertexFormat.Mode mode = rt.mode();
            List<Object> list = g.getValue();
            rt.setupRenderState();
            try {
                ShaderInstance sh = RenderSystem.getShader();
                if (sh == null) {
                    continue;
                }
                Matrix4f view = new Matrix4f(RenderSystem.getModelViewMatrix());
                sh.setDefaultUniforms(mode, view, proj, mc.getWindow());
                sh.apply();
                for (int i = 0; i < list.size(); i += 2) {
                    Section s = (Section) list.get(i);
                    Section.Batch b = (Section.Batch) list.get(i + 1);
                    MV.set(view).translate((float) (s.ox - camX), (float) (s.oy - camY), (float) (s.oz - camZ));
                    if (sh.MODEL_VIEW_MATRIX != null) {
                        sh.MODEL_VIEW_MATRIX.set(MV);
                        sh.MODEL_VIEW_MATRIX.upload();
                    }
                    b.vb.bind();
                    RenderSystem.AutoStorageIndexBuffer seq = RenderSystem.getSequentialBuffer(mode);
                    int need = mode.indexCount(b.vertices);
                    if (!seq.hasStorage(need)) {
                        seq.bind(need);
                    }
                    if (host != null) {
                        drawRunsTagged(s, b, mode, seq.type().asGLType, host, sh);
                    } else {
                        drawRuns(s, b, mode, seq.type().asGLType);
                    }
                }
                sh.clear();
            } finally {
                VertexBuffer.unbind();
                rt.clearRenderState();
            }
        }
    }

    private static void drawRuns(Section s, Section.Batch b, VertexFormat.Mode mode, int glType) {
        int runStart = -1;
        int runEnd = -1;
        long[] req = s.req;
        for (int i = 0; i < b.count.length; i++) {
            int c = b.count[i];
            if (c == 0) {
                continue;
            }
            boolean want = (req[i >> 6] & (1L << i)) != 0;
            if (want && runEnd == b.first[i]) {
                runEnd += c;
            } else {
                if (runStart >= 0) {
                    GL32.glDrawElementsBaseVertex(mode.asGLMode, mode.indexCount(runEnd - runStart), glType, 0L, runStart);
                    frameDraws++;
                    runStart = -1;
                    runEnd = -1;
                }
                if (want) {
                    runStart = b.first[i];
                    runEnd = runStart + c;
                }
            }
        }
        if (runStart >= 0) {
            GL32.glDrawElementsBaseVertex(mode.asGLMode, mode.indexCount(runEnd - runStart), glType, 0L, runStart);
            frameDraws++;
        }
    }

    /** {@link #drawRuns} that also breaks runs where the host's tag changes and tells the host before each draw. */
    private static void drawRunsTagged(Section s, Section.Batch b, VertexFormat.Mode mode, int glType,
                                       ee.vance.antimatter.api.ShaderBridge.Host host, ShaderInstance sh) {
        int runStart = -1;
        int runEnd = -1;
        int runTag = 0;
        int sentTag = Integer.MIN_VALUE;
        long[] req = s.req;
        Entry[] slots = s.slots;
        for (int i = 0; i < b.count.length; i++) {
            int c = b.count[i];
            if (c == 0) {
                continue;
            }
            boolean want = (req[i >> 6] & (1L << i)) != 0;
            int tag = want && i < slots.length && slots[i] != null ? host.blockEntityTag(slots[i].be) : 0;
            if (want && runEnd == b.first[i] && tag == runTag) {
                runEnd += c;
            } else {
                if (runStart >= 0) {
                    if (runTag != sentTag) {
                        host.beforeDraw(sh, runTag);
                        sentTag = runTag;
                    }
                    GL32.glDrawElementsBaseVertex(mode.asGLMode, mode.indexCount(runEnd - runStart), glType, 0L, runStart);
                    frameDraws++;
                    runStart = -1;
                    runEnd = -1;
                }
                if (want) {
                    runStart = b.first[i];
                    runEnd = runStart + c;
                    runTag = tag;
                }
            }
        }
        if (runStart >= 0) {
            if (runTag != sentTag) {
                host.beforeDraw(sh, runTag);
            }
            GL32.glDrawElementsBaseVertex(mode.asGLMode, mode.indexCount(runEnd - runStart), glType, 0L, runStart);
            frameDraws++;
        }
    }

    private static void rebuildDirty() {
        if (DIRTY.isEmpty()) {
            return;
        }
        long budget = 8L << 20;
        var it = DIRTY.iterator();
        while (it.hasNext() && budget > 0) {
            Section s = it.next();
            it.remove();
            long bytes = s.rebuild();
            statRebuilds++;
            statRebuildBytes += bytes;
            budget -= Math.max(bytes, 4096);
        }
    }

    // ------------------------------------------------------------------ ledger

    private static Entry entryOf(BlockEntity be, TypeProfile tp) {
        ReplayHolder h = (ReplayHolder) be;
        Object o = h.antimatter$replay();
        if (o instanceof Entry e && e.generation == generation && e.state != Entry.REMOVED) {
            return e;
        }
        Entry e = new Entry(be, tp, generation);
        h.antimatter$replay(e);
        Entry old = BY_POS.put(e.pos, e);
        if (old != null && old != e) {
            remove(old);
            BY_POS.put(e.pos, e);
        }
        return e;
    }

    private static Section sectionOf(long pos) {
        long key = SectionPos.asLong(BlockPos.getX(pos) >> 4, BlockPos.getY(pos) >> 4, BlockPos.getZ(pos) >> 4);
        Section s = SECTIONS.get(key);
        if (s == null) {
            s = new Section(key);
            SECTIONS.put(key, s);
        }
        return s;
    }

    private static void cache(Entry e) {
        e.state = Entry.CACHED;
        e.profile.cachedNow++;
        e.profile.cachedEver++;
        cachedCount++;
        Section s = sectionOf(e.pos);
        e.section = s;
        s.members.add(e);
        if (e.stream.anyT2 && !e.inBatch()) {
            s.dirty = true;
            DIRTY.add(s);
        }
        registerDeps(e);
        e.nextVerifyFrame = frame + 1 + RANDOM.nextInt(verifyPeriod);
    }

    private static void uncache(Entry e) {
        if (e.state != Entry.CACHED) {
            return;
        }
        e.profile.cachedNow--;
        cachedCount--;
        unregisterDeps(e);
        Section s = e.section;
        if (s != null && e.inBatch()) {
            s.dead++;
            if (s.dead * 4 > s.slots.length) {
                s.dirty = true;
                DIRTY.add(s);
            }
        }
        e.state = Entry.PROBING;
    }

    private static void demote(Entry e, String why) {
        uncache(e);
        e.state = Entry.PROBING;
        e.stream = null;
        e.matches = 0;
        e.strikes++;
    }

    private static void makeDynamic(Entry e) {
        uncache(e);
        e.state = Entry.DYNAMIC;
        e.stream = null;
        e.matches = 0;
        e.dynamicCount++;
        e.retryFrame = frame + Math.min(3600, 60L << Math.min(e.dynamicCount, 6));
    }

    private static void invalidate(Entry e, boolean triggered) {
        if (triggered) {
            statTriggers++;
        }
        uncache(e);
        if (e.state != Entry.REMOVED) {
            e.state = Entry.PROBING;
            e.stream = null;
            e.matches = 0;
            e.strikes = 0;
        }
    }

    private static void remove(Entry e) {
        uncache(e);
        e.state = Entry.REMOVED;
        BY_POS.remove(e.pos, e);
        Section s = e.section;
        if (s != null) {
            s.members.remove(e);
        }
        if (e.be instanceof ReplayHolder h && h.antimatter$replay() == e) {
            h.antimatter$replay(null);
        }
    }

    private static void registerDeps(Entry e) {
        if (e.depsRegistered) {
            return;
        }
        e.depsRegistered = true;
        addDeps(e, e.reads);
        addDeps(e, e.lightPos);
    }

    private static void addDeps(Entry e, long[] pos) {
        if (pos == null) {
            return;
        }
        for (long p : pos) {
            DEPS.computeIfAbsent(p, k -> new ReferenceArrayList<>()).add(e);
        }
    }

    private static void unregisterDeps(Entry e) {
        if (!e.depsRegistered) {
            return;
        }
        e.depsRegistered = false;
        removeDeps(e, e.reads);
        removeDeps(e, e.lightPos);
    }

    private static void removeDeps(Entry e, long[] pos) {
        if (pos == null) {
            return;
        }
        for (long p : pos) {
            ReferenceArrayList<Entry> l = DEPS.get(p);
            if (l != null) {
                l.remove(e);
                if (l.isEmpty()) {
                    DEPS.remove(p);
                }
            }
        }
    }

    // ------------------------------------------------------------------ triggers (render thread only)

    private static boolean live() {
        return wasActive && RenderSystem.isOnRenderThread();
    }

    /** Block entity data changed on the client (setChanged, load, setBlockState). */
    public static void onBlockEntityChanged(BlockEntity be) {
        if (!live()) {
            return;
        }
        try {
            Object o = ((ReplayHolder) be).antimatter$replay();
            if (o instanceof Entry e && e.generation == generation) {
                invalidatePos(e.pos);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
        }
    }

    /** A block changed, a block event or a block entity packet arrived at this position. */
    public static void onPosChanged(BlockPos pos) {
        if (!live() || pos == null) {
            return;
        }
        try {
            invalidatePos(pos.asLong());
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
        }
    }

    public static void onRemoved(BlockEntity be) {
        if (!live()) {
            return;
        }
        try {
            Object o = ((ReplayHolder) be).antimatter$replay();
            if (o instanceof Entry e && e.generation == generation) {
                remove(e);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.REPLAY_BE, t);
        }
    }

    private static void invalidatePos(long p) {
        Entry e = BY_POS.get(p);
        if (e != null) {
            invalidate(e, true);
        }
        ReferenceArrayList<Entry> l = DEPS.get(p);
        if (l != null) {
            for (Object o : l.toArray()) {
                invalidate((Entry) o, true);
            }
        }
    }

    /** Resource reload, level change, allChanged, runtime toggle: drop everything. */
    public static void clearAll() {
        if (!RenderSystem.isOnRenderThread()) {
            return;
        }
        try {
            for (Section s : SECTIONS.values()) {
                s.free();
            }
        } catch (Throwable t) {
            Log.warn("Replay: freeing section buffers failed: " + t);
        }
        SECTIONS.clear();
        DIRTY.clear();
        TOUCHED.clear();
        GROUPS.clear();
        // Entries hang off their block entities too (holder field): unhook them, or a paused or failed replay keeps
        // every old stream (native buffers) alive until the chunk unloads.
        for (Entry e : BY_POS.values()) {
            if (e.be instanceof ReplayHolder h && h.antimatter$replay() == e) {
                h.antimatter$replay(null);
            }
        }
        BY_POS.clear();
        DEPS.clear();
        TypeProfile.clear();
        TypeInfo.clear();
        recorder.close();
        recorder = new Recorder();
        cachedCount = 0;
        generation++;
        pendingEntry = null;
        Taint.KEY_READS.clear();
        // The next frame picks the level up again; until then nothing here may keep a world the player left.
        level = null;
    }

    // ------------------------------------------------------------------ stats

    public static List<String> stats() {
        List<String> out = new ArrayList<>();
        if (!Feature.REPLAY_BE.on()) {
            out.add("Replay is off (replay.be=false in antimatter.properties" + (Guard.failed(Feature.REPLAY_BE) ? ", or it failed this session" : "") + ")");
            return out;
        }
        if (irisBlocked) {
            out.add("Replay is standing aside: an Iris shader pack is active (v0 has no shadow pass support)");
            return out;
        }
        if (!runtimeOn) {
            out.add("Replay is paused (/antimatter replay on)");
            return out;
        }
        int cached = 0;
        int probing = 0;
        int dynamic = 0;
        for (Entry e : BY_POS.values()) {
            switch (e.state) {
                case Entry.CACHED -> cached++;
                case Entry.DYNAMIC -> dynamic++;
                case Entry.PROBING -> probing++;
                default -> {
                }
            }
        }
        long gpu = 0;
        int batches = 0;
        for (Section s : SECTIONS.values()) {
            gpu += s.gpuBytes;
            batches += s.batches.length;
        }
        int dynTypes = 0;
        for (TypeProfile p : TypeProfile.all()) {
            if (p.dynamic) {
                dynTypes++;
            }
        }
        out.add(String.format("Replay: %d cached, %d probing, %d dynamic block entities; %d dynamic types", cached, probing, dynamic, dynTypes));
        out.add(String.format("Per frame: %.0f replayed (%d without the per-block-entity loop), %.0f immediate, %.0f section draws%s", emaReplayed, frameFast, emaImmediate, emaDraws,
                frameGeneric > 0 ? ", " + frameGeneric + " re-emitted through another mod's consumer" : ""));
        out.add(String.format("Renderer time skipped %.2f ms (measured cost per type x replayed); spent: re-checks %.2f, CPU copies %.2f, section draws %.2f ms",
                emaSkippedMs, emaVerifyMs, emaCopyMs, emaAnchorMs));
        out.add(String.format("Saved about %.2f ms per frame on the render thread (est.: key checks not subtracted, vanilla's upload and draw of these vertices not added)",
                emaSkippedMs - emaVerifyMs - emaCopyMs - emaAnchorMs));
        out.add(String.format("Verify: %d checks (each cached one every %d frames), %d failures without trigger; %d triggers; %d captures",
                statVerifies, verifyPeriod, statVerifyFails, statTriggers, statCaptures));
        int masked = 0;
        for (TypeProfile p : TypeProfile.all()) {
            masked += p.fpMaskedCount;
        }
        out.add(String.format("State fingerprint: %d same-frame re-checks, %d changes caught, %d noisy fields masked; %d pose-dependent captures refused",
                statFpChecks, statFpCaught, masked, statPoseFails));
        int keyed = 0;
        for (Entry e : BY_POS.values()) {
            if (e.state == Entry.CACHED && e.keyReads != null) {
                keyed++;
            }
        }
        out.add(String.format("Keyed on player, camera, crosshair or time: %d cached; %d re-checks after an input moved, %d changed the output, %d paused (inputs moving every frame)",
                keyed, statKeyedChecks, statKeyedChanges, statKeyedChurn));
        out.add(String.format("GPU: %d sections, %d batches, %.1f MB; %d rebuilds (%.1f MB)", SECTIONS.size(), batches, gpu / 1048576.0,
                statRebuilds, statRebuildBytes / 1048576.0));
        List<TypeProfile> types = new ArrayList<>(TypeProfile.all());
        types.sort((a, b) -> Long.compare(b.captures, a.captures));
        for (int i = 0; i < Math.min(8, types.size()); i++) {
            TypeProfile p = types.get(i);
            out.add(String.format(" %s: %d cached, %.1f us/render, %s", p.name, p.cachedNow, p.berNs / 1000.0,
                    p.dynamic ? "dynamic (" + p.reason + ")" : p.taintBits != 0 ? "some read " + Taint.names(p.taintBits) : "static"));
        }
        return out;
    }
}
