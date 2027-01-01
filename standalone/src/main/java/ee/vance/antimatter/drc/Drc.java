package ee.vance.antimatter.drc;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.GpuTimer;
import ee.vance.antimatter.frame.Governor;
import ee.vance.antimatter.frame.MotionClock;
import ee.vance.antimatter.frame.MouseHooks;
import ee.vance.antimatter.machine.Machine;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Display-rate camera (DRC). Camera turns are what a player feels most, and a pure turn of a finished frame is a
 * depth-free homography (exact except the screen edge it reveals), so turns can be shown at display rate even when
 * the CPU takes much longer than one refresh to make a frame.
 *
 * <ol>
 *   <li>Split: at the end of the world pass the world colour is copied aside and {@link Layering} keeps the world's
 *       transmittance in the main target's alpha while the hand and HUD draw. Colour stays vanilla's, bit for bit.</li>
 *   <li>Late latch (every real frame): right before the swap, the mouse motion that arrived after the frame's camera
 *       was set turns the world layer; hand and HUD stay put. No motion pending: vanilla's image, untouched.</li>
 *   <li>Present points: inside long CPU frames (entity, block entity, particle and tick loops) the last finished
 *       frame is turned to the newest mouse position and swapped, at display rate, with input callbacks other than
 *       cursor movement deferred ({@link InputDeferral}). Only while the CPU is the limit: one GL context is one
 *       in-order GPU queue, so when the GPU is the limit a mid-frame present would only queue behind the frame.</li>
 * </ol>
 * Steps aside (per frame, with the reason counted) for screens, third person, riding, cinematic camera, post effects,
 * glowing outlines, Iris shader packs, resolution scaling and draws that cannot be layered. A prediction auditor
 * compares each real turn with the vanilla look math and turns DRC off for the session when a mod changes look
 * handling. Render thread only.
 */
public final class Drc {
    private static final long STILL_NS = 250_000_000L;
    private static final int MAX_POINTS = 64;

    /** One finished frame: its world layer and the camera it was made with. */
    static final class Layer {
        int world;
        float camYaw;
        float camPitch;
        float camRoll;
        float playerYaw;
        float playerPitch;
        final Matrix4f projection = new Matrix4f();
        boolean vignette;
        final float[] vigColor = new float[3];
        int vigTexture;
        int width;
        int height;

        void copyFrom(Layer o) {
            world = o.world;
            camYaw = o.camYaw;
            camPitch = o.camPitch;
            camRoll = o.camRoll;
            playerYaw = o.playerYaw;
            playerPitch = o.playerPitch;
            projection.set(o.projection);
            vignette = o.vignette;
            System.arraycopy(o.vigColor, 0, vigColor, 0, 3);
            vigTexture = o.vigTexture;
            width = o.width;
            height = o.height;
        }
    }

    static final Layer CUR = new Layer();
    static final Layer PREV = new Layer();
    static boolean prevValid;
    static boolean split;
    private static int cur;
    private static RenderTarget main;

    // Present points.
    static boolean armed;
    private static long nextDue;
    private static long lastPresent;
    private static int pointsThisFrame;
    private static long lastPoint;
    private static int cpuBoundVotes;
    private static boolean cpuBound;

    // Mouse and look model.
    private static final double[] PEEK = new double[2];
    private static long lastMouse;
    private static final long[] REPORTS = new long[1024];
    private static int repHead;
    private static int repSize;
    private static long frameCutoff;
    private static long pendingCutoff;
    private static float lastShownYaw = Float.NaN;
    // Every present (real or synthetic): time, yaw and pitch shown, kind.
    private static final int LOG = 1 << 15;
    private static long logCount;
    private static long arrivals;
    private static double arrivedX;
    private static float pendingYaw;
    private static float pendingPitch;
    private static byte pendingKind;
    private static float lastShownPitch = Float.NaN;

    // Prediction auditor.
    private static float auditYaw;
    private static float auditPitch;
    private static double auditCounts;
    private static boolean auditArmed;
    private static int auditMiss;
    private static boolean predictionOff;
    private static String predictionWhy = "";

    private static int maxPoints = MAX_POINTS;

    private static boolean outlines;
    private static boolean outlinesPrev;
    private static boolean selfTested;
    private static boolean selfTestOk = true;
    private static String selfTestNote = "not run yet";
    private static boolean irisChecked;
    private static Object irisApi;
    private static java.lang.reflect.Method irisInUse;

    private Drc() {
    }

    /** Nothing of the display-rate camera or frame generation can run this frame (no split, no layering). */
    public static boolean idle() {
        return !on();
    }

    private static boolean on() {
        return Feature.DRC_LATCH.on() || Feature.DRC_POINTS.on() || ee.vance.antimatter.fg.FrameGen.wanted();
    }

    private static boolean fg() {
        return ee.vance.antimatter.fg.FrameGen.working();
    }

    private static boolean latchOn() {
        return Feature.DRC_LATCH.on() && !fg();
    }

    private static boolean pointsOn() {
        return Feature.DRC_POINTS.on() && !fg();
    }

    // ------------------------------------------------------------------ frame flow

    /** runTick head. */
    public static void frameBegin() {
        if (!on()) {
            return;
        }
        try {
            if (Layering.active) {
                Layering.abort("the previous frame never reached its blit");
            }
            if (fg()) {
                ee.vance.antimatter.fg.FrameGen.frameBegin();
            }
            split = false;
            outlinesPrev = outlines;
            outlines = false;
            if (pointsThisFrame > 0) {
                DrcStats.framesWithPoints++;
                DrcStats.maxPointsPerFrame = Math.max(DrcStats.maxPointsPerFrame, pointsThisFrame);
            }
            pointsThisFrame = 0;
            lastPoint = 0;
            if (!selfTested) {
                earlySelfTest();
            }
            armed = decideArm();
        } catch (Throwable t) {
            fail(t);
        }
    }

    /**
     * The first time a world is up, at a frame start (state is put back exactly): the self-test, the targets and the
     * warp program, so the first turn does not pay for them (shader compile showed as a 0.5 s hitch on llvmpipe).
     */
    private static void earlySelfTest() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.getOverlay() != null) {
            return;
        }
        RenderTarget t = mc.getMainRenderTarget();
        Warp.ensure(t.width, t.height);
        runSelfTest();
    }

    private static boolean runSelfTest() {
        selfTested = true;
        String bad = SelfTest.run();
        selfTestOk = bad == null;
        selfTestNote = bad == null ? "passed" : bad;
        if (bad != null) {
            Log.info("Display-rate camera is off: the self-test failed on this driver: " + bad);
            Guard.disable(Feature.DRC_LATCH, "self-test failed");
            Guard.disable(Feature.DRC_POINTS, "self-test failed");
            return false;
        }
        Log.info("Display-rate camera: self-test passed (exact layering and identity composite on this driver)");
        return true;
    }

    /** Whether DRC may use this frame (direct present must then keep the vanilla path). */
    public static boolean wantsFrame() {
        if (!on()) {
            return false;
        }
        if (armed) {
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        return blocker(mc) == null && (fg() || System.nanoTime() - lastMouse < STILL_NS);
    }

    /** GameRenderer.renderLevel, after the world and AFTER_LEVEL, before the hand. */
    public static void split(Matrix4f projection, boolean renderHand) {
        // A scaled world is copied up to the full size main target first, whichever hook runs first (with the same
        // hand clear knowledge as the render scale hook, so the dead depth copy is left out whichever runs first).
        ee.vance.antimatter.scale.RenderScale.finishLevel(renderHand);
        if (!on() || split || (!Feature.DRC_LATCH.on() && !Feature.DRC_POINTS.on() && !fg())) {
            return;
        }
        long t0 = System.nanoTime();
        try {
            Minecraft mc = Minecraft.getInstance();
            String why = blocker(mc);
            if (why == null && !fg() && t0 - lastMouse >= STILL_NS) {
                why = "mouse still";
            }
            if (why == null && ee.vance.antimatter.present.DirectPresent.active) {
                why = "direct present frame";
            }
            RenderTarget target = mc.getMainRenderTarget();
            if (why == null && (target.width != mc.getWindow().getWidth() || target.height != mc.getWindow().getHeight()
                    || target.frameBufferId <= 0)) {
                why = "main target differs from the window";
            }
            if (why != null) {
                if (why.equals("mouse still")) {
                    DrcStats.stillFrames++;
                } else {
                    DrcStats.skip(why);
                }
                return;
            }
            Warp.ensure(target.width, target.height);
            if (!selfTested && !runSelfTest()) {
                return;
            }
            // Order-free runs held back by the batcher belong to the world: draw them before the copy.
            if (ee.vance.antimatter.batch.Batcher.hasPending()) {
                ee.vance.antimatter.batch.Batcher.flushBeforeForeignDraw();
            }
            main = target;
            Warp.ensure(target.width, target.height);
            Warp.copy(target.frameBufferId, Warp.WORLD_FBO[cur], target.width, target.height);
            Warp.clearAlpha(target.frameBufferId);
            Layering.begin(target.frameBufferId);
            Camera cam = mc.gameRenderer.getMainCamera();
            LocalPlayer p = mc.player;
            CUR.world = cur;
            CUR.camYaw = cam.getYRot();
            CUR.camPitch = cam.getXRot();
            CUR.camRoll = cam.getRoll();
            CUR.playerYaw = p.getYRot();
            CUR.playerPitch = p.getXRot();
            CUR.projection.set(projection);
            CUR.width = target.width;
            CUR.height = target.height;
            split = true;
            if (fg()) {
                ee.vance.antimatter.fg.FrameGen.onSplit(projection, target, ((RenderTargetDrc) target).antimatter$drcDepthTexture());
            }
            DrcStats.splitFrames++;
            DrcStats.splitNs += System.nanoTime() - t0;
            DrcStats.splitCount++;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Right before the frame's blit to the window. */
    public static void beforeBlit() {
        if (Layering.active) {
            try {
                Layering.end();
            } catch (Throwable t) {
                fail(t);
            }
        }
    }

    /** Head of flipFrame: deferred input reaches the game where vanilla would have seen it. */
    public static void flipHead() {
        if (!on()) {
            return;
        }
        try {
            if (Layering.active) {
                Layering.abort("no blit");
            }
            InputDeferral.replay();
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Right before the real swap (after vanilla's poll): late latch, keep the finished layer. */
    public static void beforeSwap() {
        if (!on()) {
            return;
        }
        long now = System.nanoTime();
        try {
            Minecraft mc = Minecraft.getInstance();
            Camera cam = mc.gameRenderer.getMainCamera();
            float shownYaw = cam.getYRot();
            float shownPitch = cam.getXRot();
            long cutoff = frameCutoff != 0 ? frameCutoff : now;
            boolean ok = split && Layering.layerable;
            if (split && !Layering.layerable) {
                DrcStats.skip(Layering.why);
            }
            if (ok) {
                CUR.vignette = Layering.vignette;
                System.arraycopy(Layering.VIGNETTE_COLOR, 0, CUR.vigColor, 0, 3);
                CUR.vigTexture = Layering.vignetteTexture;
                float[] turn = predictedTurn(CUR, now);
                if (latchOn() && turn != null) {
                    float dy = turn[0];
                    float dp = turn[1];
                    if (Math.abs(dy) + Math.abs(dp) > 1e-4f) {
                        long c0 = System.nanoTime();
                        Matrix3f h = WarpMath.inverseWarp(CUR.projection, CUR.camYaw, CUR.camPitch, CUR.camRoll,
                                CUR.camYaw + dy, CUR.camPitch + dp, CUR.camRoll, new Matrix3f());
                        composite(((RenderTargetDrc) main).antimatter$drcColorTexture(), Warp.WORLD_TEX[CUR.world], h, CUR);
                        DrcStats.compositeNs += System.nanoTime() - c0;
                        DrcStats.compositeCount++;
                        DrcStats.latchedFrames++;
                        DrcStats.latchDegSum += Math.abs(dy) + Math.abs(dp);
                        DrcStats.reveal(WarpMath.revealed(h, 32, 18));
                        shownYaw = CUR.camYaw + dy;
                        shownPitch = CUR.camPitch + dp;
                        cutoff = now;
                    }
                }
                if (pointsOn()) {
                    Warp.copy(main.frameBufferId, Warp.frameFbo, CUR.width, CUR.height);
                    PREV.copyFrom(CUR);
                    prevValid = true;
                } else {
                    prevValid = false;
                }
                cur ^= 1;
            } else {
                prevValid = false;
            }
            byte kind = (byte) (shownYaw != cam.getYRot() || shownPitch != cam.getXRot() ? 1 : 0);
            if (ee.vance.antimatter.fg.FrameGen.wanted()) {
                float[] fgShown = ee.vance.antimatter.fg.FrameGen.beforeSwap(ok, main == null ? 0 : main.frameBufferId);
                if (fgShown != null) {
                    shownYaw = fgShown[0];
                    shownPitch = fgShown[1];
                    kind = 5; // a real swap showing a generated (in-between) frame
                }
            }
            noteShown(shownYaw, shownPitch);
            pendingYaw = shownYaw;
            pendingPitch = shownPitch;
            pendingKind = kind;
            pendingCutoff = cutoff;
            frameCutoff = 0;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Right after the real swap returned. */
    public static void afterSwap() {
        if (!on()) {
            return;
        }
        long now = System.nanoTime();
        DrcStats.realPresents++;
        presented(now, pendingCutoff, false);
        if (!ee.vance.antimatter.fg.FgPresenter.running()) {
            log(pendingYaw, pendingPitch, pendingKind); // (the present thread logs its own presents)
        }
        if (ee.vance.antimatter.fg.FrameGen.active()) {
            ee.vance.antimatter.fg.FrameGen.afterSwap(now); // also while idle: it decides when to look again
        }
        nextDue = now + (long) (0.95 * targetIntervalNs());
    }

    // ------------------------------------------------------------------ present points

    /** A cheap point inside a long CPU loop: presents a turned copy of the last frame when one is due. */
    public static void point() {
        if (ee.vance.antimatter.fg.FrameGen.armed && RenderSystem.isOnRenderThread()) {
            ee.vance.antimatter.fg.FrameGen.point();
            return;
        }
        if (ee.vance.antimatter.fg.FgPresenter.running() && RenderSystem.isOnRenderThread()) {
            ee.vance.antimatter.fg.FrameGen.lookInput(System.nanoTime());
            return;
        }
        if (!armed || !RenderSystem.isOnRenderThread()) {
            return;
        }
        long now = System.nanoTime();
        if (lastPoint != 0) {
            DrcStats.GAPS.addNs(now - lastPoint);
        }
        lastPoint = now;
        if (now >= nextDue) {
            presentNow(now);
        }
    }

    private static void presentNow(long now) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (!prevValid || mc.screen != null || mc.getOverlay() != null || pointsThisFrame >= maxPoints
                    || ee.vance.antimatter.present.DirectPresent.active || Layering.active) {
                return;
            }
            long window = mc.getWindow().getWindow();
            InputDeferral.poll(window);
            long polled = System.nanoTime();
            float[] turn = predictedTurn(PREV, polled);
            if (turn == null) {
                armed = false;
                return;
            }
            Matrix3f h = WarpMath.inverseWarp(PREV.projection, PREV.camYaw, PREV.camPitch, PREV.camRoll,
                    PREV.camYaw + turn[0], PREV.camPitch + turn[1], PREV.camRoll, new Matrix3f());
            composite(Warp.frameTex, Warp.WORLD_TEX[PREV.world], h, PREV);
            DrcStats.reveal(WarpMath.revealed(h, 32, 18));
            GLFW.glfwSwapBuffers(window);
            long done = System.nanoTime();
            pointsThisFrame++;
            DrcStats.syntheticPresents++;
            DrcStats.pointNs += done - now;
            DrcStats.pointCount++;
            noteShown(PREV.camYaw + turn[0], PREV.camPitch + turn[1]);
            presented(done, polled, true);
            log(PREV.camYaw + turn[0], PREV.camPitch + turn[1], (byte) 2);
            nextDue = done + (long) (0.95 * targetIntervalNs());
            lastPoint = 0;
        } catch (Throwable t) {
            armed = false;
            Guard.fail(Feature.DRC_POINTS, t);
        }
    }

    /** The warp composite into the window. */
    private static void composite(int frameTexture, int worldTexture, Matrix3f h, Layer l) {
        Warp.composite(frameTexture, worldTexture, h, l.vignette, l.vigColor, l.vigTexture, l.width, l.height, 0);
        return;
    }

    private static boolean decideArm() {
        maxPoints = MAX_POINTS;
        if (!pointsOn()) {
            return false;
        }
        String why = null;
        Minecraft mc = Minecraft.getInstance();
        if (!prevValid) {
            why = "no finished layer";
        } else if (mc.options.enableVsync().get()) {
            why = "VSync on (untested)";
        } else {
            why = blocker(mc);
        }
        boolean bound = updateCpuBound();
        if (why == null && !bound && !"always".equals(Config.drcPointsWhen)) {
            why = cpuWhy;
        }
        if (why != null) {
            DrcStats.notArmed(why);
            return false;
        }
        nextDue = Math.max(nextDue, lastPresent + (long) (0.95 * targetIntervalNs()));
        return true;
    }

    private static String cpuWhy = "";

    /** CPU-bound with hysteresis: the frame is long and the GPU is mostly idle (timer queries, else the Governor). */
    private static boolean updateCpuBound() {
        double interval = targetIntervalNs();
        double cpu = FrameTimeline.cpuTime();
        boolean longFrames = cpu > 1.3 * interval;
        boolean gpuIdle;
        if (GpuTimer.supported() && GpuTimer.gpuTime() > 0) {
            gpuIdle = GpuTimer.gpuTime() < 0.6 * cpu;
        } else {
            gpuIdle = Governor.verdict() == Governor.Verdict.CPU_BOUND;
        }
        boolean vote = longFrames && gpuIdle;
        cpuBoundVotes = vote ? Math.min(10, cpuBoundVotes + 1) : Math.max(-10, cpuBoundVotes - 1);
        if (cpuBoundVotes >= 5) {
            cpuBound = true;
        } else if (cpuBoundVotes <= -5) {
            cpuBound = false;
        }
        cpuWhy = !longFrames ? "frames shorter than a display interval" : !gpuIdle ? "GPU-bound" : "settling";
        return cpuBound;
    }

    static double targetIntervalNs() {
        int hz = Config.drcTargetHz > 0 ? Config.drcTargetHz : Machine.refreshHz > 0 ? Machine.refreshHz : 60;
        return 1e9 / hz;
    }

    // ------------------------------------------------------------------ look model

    /**
     * The camera turn (degrees yaw, pitch) between a layer's camera and where the next real frame will point, from
     * the player's current rotation plus mouse motion not yet applied. Null when it cannot be predicted.
     */
    private static float[] predictedTurn(Layer l, long now) {
        if (predictionOff) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null) {
            return null;
        }
        double[] c = pendingCounts(mc, now);
        double per = WarpMath.degreesPerCount(mc.options.sensitivity().get(), mc.options.getCameraType().isFirstPerson() && p.isScoping());
        boolean invert = mc.options.invertYMouse().get();
        float yaw = p.getYRot() + WarpMath.turnDegrees(c[0], per);
        float pitch = WarpMath.pitchAfter(p.getXRot(), c[1], per, invert);
        float dy = yaw - l.playerYaw;
        float dp = pitch - l.playerPitch;
        float max = Config.drcMaxTurn10 / 10f;
        if (Math.abs(dy) > max || Math.abs(dp) > max) {
            DrcStats.skip("turn larger than " + max + " degrees");
            return null;
        }
        return new float[]{dy, dp};
    }

    private static double[] pendingCounts(Minecraft mc, long now) {
        if (Feature.MOUSE_RESAMPLE.on()) {
            // Everything received, not only what the resampler has released by now: a warp is a prediction of where
            // the camera points once those counts are applied, and the lowest latency is the point of it.
            return MouseHooks.RESAMPLER.peek(now + 1_000_000_000L, PEEK);
        }
        DrcMouse m = (DrcMouse) mc.mouseHandler;
        PEEK[0] = m.antimatter$drcDX();
        PEEK[1] = m.antimatter$drcDY();
        return PEEK;
    }

    /** Frame generation: event poll inside a frame, input other than cursor movement deferred to the frame end. */
    public static void pollDeferred(long window) {
        InputDeferral.poll(window);
    }

    /** Frame generation showed a frame of its own at {@code now}, input up to {@code cutoff}. */
    public static void externalPresent(long now, long cutoff, float yaw, float pitch, byte kind) {
        ee.vance.antimatter.hud.FpsOverlay.onExtraFrame();
        noteShown(yaw, pitch);
        presented(now, cutoff, true);
        log(yaw, pitch, kind);
    }

    /** The player's yaw and pitch once the mouse motion received so far is applied (null when not predictable). */
    /** Mouse counts received since the stats reset (the presents log's recv column). */
    public static double arrived() {
        return arrivedX;
    }

    public static float[] predictedPlayerAngles(long now) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || predictionOff || mc.options.smoothCamera) {
            return null;
        }
        double[] c = pendingCounts(mc, now);
        double per = WarpMath.degreesPerCount(mc.options.sensitivity().get(), mc.options.getCameraType().isFirstPerson() && p.isScoping());
        return new float[]{p.getYRot() + WarpMath.turnDegrees(c[0], per),
                WarpMath.pitchAfter(p.getXRot(), c[1], per, mc.options.invertYMouse().get())};
    }

    /** An entity is drawn with a glowing outline this frame (the outline layer is composited after the hand). */
    public static void onGlow() {
        outlines = true;
    }

    /** MouseHandler.onMove produced motion ({@code dx} counts) at {@code now}. */
    public static void onMouseReport(long now, double dx) {
        lastMouse = now;
        arrivedX += dx;
        int a = (int) (arrivals++ & (LOG - 1));
        if (repSize == REPORTS.length) {
            repHead = (repHead + 1) % REPORTS.length;
            repSize--;
        }
        REPORTS[(repHead + repSize) % REPORTS.length] = now;
        repSize++;
    }

    /** Before turnPlayer consumes {@code dx, dy} counts (after resampling). */
    public static void beforeTurn(double dx, double dy) {
        long now = System.nanoTime();
        long cutoff = now;
        if (Feature.MOUSE_RESAMPLE.on() && Feature.MSF_CLOCK.on()) {
            cutoff = Math.min(now, MotionClock.lastSample());
        }
        frameCutoff = cutoff;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.smoothCamera || (dx == 0 && dy == 0)) {
            auditArmed = false;
            return;
        }
        auditYaw = mc.player.getYRot();
        auditPitch = mc.player.getXRot();
        auditCounts = dx;
        auditArmed = true;
    }

    /** After turnPlayer: does the game turn the way the vanilla math predicts? */
    public static void afterTurn() {
        if (!auditArmed) {
            return;
        }
        auditArmed = false;
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer p = mc.player;
        if (p == null || Math.abs(auditCounts) < 0.5) {
            return;
        }
        double per = WarpMath.degreesPerCount(mc.options.sensitivity().get(), mc.options.getCameraType().isFirstPerson() && p.isScoping());
        float predicted = WarpMath.turnDegrees(auditCounts, per);
        float actual = p.getYRot() - auditYaw;
        boolean match = Math.abs(actual - predicted) <= 1e-3f + 0.02f * Math.abs(predicted);
        if (match) {
            auditMiss = Math.max(0, auditMiss - 1);
        } else {
            auditMiss += 2;
            if (auditMiss >= 40 && !predictionOff) {
                predictionOff = true;
                predictionWhy = String.format(Locale.ROOT, "look handling differs from vanilla (turn %.3f, predicted %.3f)", actual, predicted);
                Log.info("Display-rate camera steps aside for this session: " + predictionWhy + ". A mod changes how the mouse turns the camera.");
            }
        }
    }

    private static void noteShown(float yaw, float pitch) {
        if (Float.isNaN(lastShownYaw) || Math.abs(yaw - lastShownYaw) > 1e-4f || Math.abs(pitch - lastShownPitch) > 1e-4f) {
            DrcStats.cameraUpdates++;
        }
        lastShownYaw = yaw;
        lastShownPitch = pitch;
    }

    private static void log(float yaw, float pitch, byte kind) {
        int i = (int) (logCount++ & (LOG - 1));
    }

    /** A present (real or synthetic) at {@code now} shows every mouse report up to {@code cutoff}. */
    private static void presented(long now, long cutoff, boolean synthetic) {
        if (lastPresent != 0) {
            DrcStats.DISPLAY.addNs(now - lastPresent);
        }
        lastPresent = now;
        (synthetic ? DrcStats.AGE_SYNTH : DrcStats.AGE_REAL).addNs(now - cutoff);
        while (repSize > 0 && REPORTS[repHead] <= cutoff) {
            DrcStats.LATENCY.addNs(now - REPORTS[repHead]);
            repHead = (repHead + 1) % REPORTS.length;
            repSize--;
        }
    }

    // ------------------------------------------------------------------ conditions

    /** Null when DRC may work on this frame, else why not. */
    private static String blocker(Minecraft mc) {
        if (!selfTestOk) {
            return "self-test failed";
        }
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            return "no world";
        }
        if (mc.screen != null || mc.getOverlay() != null) {
            return "a screen is open";
        }
        if (ee.vance.antimatter.frame.WindowReturn.fullFrame() || !mc.isWindowActive() || !mc.mouseHandler.isMouseGrabbed()) {
            return "mouse not grabbed";
        }
        if (predictionOff) {
            return predictionWhy;
        }
        if (!mc.options.getCameraType().isFirstPerson() || mc.gameRenderer.getMainCamera().isDetached()) {
            return "third person";
        }
        if (mc.getCameraEntity() != p) {
            return "spectating an entity";
        }
        if (p.isPassenger() || p.isSleeping()) {
            return "riding or sleeping";
        }
        if (mc.options.smoothCamera) {
            return "cinematic camera";
        }
        if (mc.gameRenderer.currentEffect() != null) {
            return "post effect";
        }
        if (outlines || outlinesPrev) {
            return "glowing outlines";
        }
        if (irisPack()) {
            return "Iris shader pack";
        }
        return null;
    }

    private static boolean irisPack() {
        if (!irisChecked) {
            irisChecked = true;
            try {
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = c.getMethod("getInstance").invoke(null);
                irisInUse = c.getMethod("isShaderPackInUse");
            } catch (Throwable t) {
                irisApi = null;
            }
        }
        if (irisApi == null) {
            return false;
        }
        try {
            return (Boolean) irisInUse.invoke(irisApi);
        } catch (Throwable t) {
            return true;
        }
    }

    private static void fail(Throwable t) {
        try {
            Layering.abort("failure");
        } catch (Throwable ignored) {
        }
        armed = false;
        prevValid = false;
        split = false;
        Guard.fail(Feature.DRC_LATCH, t);
        Guard.fail(Feature.DRC_POINTS, t);
    }

    public static void resetStats() {
        DrcStats.reset();
        ee.vance.antimatter.fg.FgPresenter.markLog();
        logCount = 0;
        arrivals = 0;
        arrivedX = 0;
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        double s = DrcStats.seconds();
        out.add(String.format(Locale.ROOT, "DRC: late latch %s, present points %s (%s), target %.0f Hz, self-test %s",
                Feature.DRC_LATCH.on() ? "on" : "off", Feature.DRC_POINTS.on() ? "on" : "off", Config.drcPointsWhen,
                1e9 / targetIntervalNs(), selfTestNote));
        out.add(String.format(Locale.ROOT, "Real %.1f FPS, displayed camera %.1f updates/s, presents %.1f/s (%.1f synthetic/s), %.2f points per frame (max %d)",
                DrcStats.realPresents / s, DrcStats.cameraUpdates / s, (DrcStats.realPresents + DrcStats.syntheticPresents) / s,
                DrcStats.syntheticPresents / s, DrcStats.realPresents == 0 ? 0 : DrcStats.syntheticPresents / (double) DrcStats.realPresents,
                DrcStats.maxPointsPerFrame));
        out.add("Display interval: " + DrcStats.DISPLAY.line());
        out.add("Look latency, mouse event to present: " + DrcStats.LATENCY.line());
        out.add("Input age at present, real frames: " + DrcStats.AGE_REAL.line());
        if (DrcStats.AGE_SYNTH.n > 0) {
            out.add("Input age at present, present points: " + DrcStats.AGE_SYNTH.line());
        }
        out.add(String.format(Locale.ROOT, "Late latch: %d of %d split frames warped, avg turn %.3f deg; edges revealed avg %.2f%%, max %.2f%% (clamped)",
                DrcStats.latchedFrames, DrcStats.splitFrames, DrcStats.latchedFrames == 0 ? 0 : DrcStats.latchDegSum / DrcStats.latchedFrames,
                DrcStats.revealSamples == 0 ? 0 : 100 * DrcStats.revealSum / DrcStats.revealSamples, 100 * DrcStats.revealMax));
        out.add(String.format(Locale.ROOT, "CPU cost: split %.0f us, latch composite %.0f us, present point %.0f us (poll, state, draw, swap)",
                avgUs(DrcStats.splitNs, DrcStats.splitCount), avgUs(DrcStats.compositeNs, DrcStats.compositeCount),
                avgUs(DrcStats.pointNs, DrcStats.pointCount)));
        out.add("Skipped frames: " + DrcStats.top(DrcStats.SKIPS, 5) + "; not split while the mouse was still: " + DrcStats.stillFrames);
        if (Feature.DRC_POINTS.on()) {
            out.add("Present points not armed: " + DrcStats.top(DrcStats.NOT_ARMED, 4) + "; gaps between points: " + DrcStats.GAPS.line());
            out.add("Input events deferred to the frame end: " + InputDeferral.deferredTotal());
        }
        if (predictionOff) {
            out.add("Stepped aside: " + predictionWhy);
        }
        return out;
    }

    private static double avgUs(long ns, long n) {
        return n == 0 ? 0 : ns / 1e3 / n;
    }
}
