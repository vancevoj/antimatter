package ee.vance.antimatter.fg;

import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.drc.Drc;
import ee.vance.antimatter.drc.Layering;
import ee.vance.antimatter.frame.FrameTimeline;
import ee.vance.antimatter.frame.MotionClock;
import ee.vance.antimatter.present.GpuSpan;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Frame generation (opt-in, T3): 2x or 4x shown frames per real frame, on every GL 3.3 GPU, without optical flow.
 *
 * <p>The game knows the motion of every pixel exactly: the static world moves only by the camera (depth plus both
 * cameras), entities by their velocity (tick positions). Each real frame keeps its HUD-less world layer, depth, an
 * entity velocity image and the finished frame (the world's transmittance in alpha, from the display-rate camera's
 * layering). A generated frame reprojects one or two real frames to its own instant and camera, fills disocclusions
 * from the background, and puts the real HUD on top unwarped, exactly as the late latch does.
 * <ul>
 *   <li>Extrapolate (default): from the newest real frame (the one before fills holes), shown after it at even
 *       spacing; the camera turns with the newest mouse motion. No added latency; disocclusion holes are filled.</li>
 *   <li>Interpolate: between the two newest real frames; the real frame is shown one slot later than it was ready, so
 *       about (n - 1) / n of a real frame of latency is added; smoothest motion, fewest holes.</li>
 * </ul>
 * Generated frames are presented at the display-rate camera's present points inside long CPU frames, at frame start,
 * and inside the frame limiter's wait. Steps aside with the display-rate camera's rules (screens, third person, shader
 * packs, non-layerable HUD draws). Render thread only.
 */
public final class FrameGen {
    /** Present points route here while generated frames are queued. */
    public static boolean armed;

    static final class Slot {
        final FgMath.Cam cam = new FgMath.Cam();
        float playerYaw;
        float playerPitch;
        boolean valid;
        long present;
        boolean vignette;
        final float[] vigColor = new float[3];
        int vigTex;
    }

    private static final Slot[] SLOTS = {new Slot(), new Slot(), new Slot(), new Slot()};

    static Slot slot(int i) {
        return SLOTS[i];
    }
    private static int cur = -1;      // slot of the newest finished real frame
    private static int prev = -1;     // slot of the one before
    private static int capturing = -1;

    private record Entry(long due, boolean real, int i, int n, long content, int slotA, int slotB) {
    }

    private static final ArrayDeque<Entry> QUEUE = new ArrayDeque<>();

    // Entities of the frame being rendered: min xyz, max xyz, velocity xyz (camera-relative, blocks, blocks/s).
    private static FloatBuffer boxes = MemoryUtil.memAllocFloat(9 * 256);
    private static int boxCount;

    private static boolean init;
    private static boolean usable;
    private static String state = "not started";

    // Stats.
    static long realShown;
    static long generated;
    static long realLate;
    static long late;
    static long missed;
    static long genNs;
    static long holePixels;
    static long holeSamples;
    static long startNs = System.nanoTime();
    static double holeMax;
    static GpuSpan GPU = new GpuSpan();
    private static int genCount;

    private FrameGen() {
    }

    // ------------------------------------------------------------------ switches

    public static boolean wanted() {
        return Feature.FRAMEGEN.on();
    }

    /** Generation runs this session (feature on, a mode, the backend usable). */
    public static boolean active() {
        return Feature.FRAMEGEN.on() && !ee.vance.antimatter.frame.WindowReturn.fullFrame() && n() > 1 && (!init || usable);
    }

    // Measured cost of a generated frame (CPU to swap return, or GPU time if larger), and the reduction it forces.
    private static double costNs;
    static long reduced;

    /**
     * Generated frames per real frame actually planned: the chosen multiplier, halved (4x, 2x, none) while a
     * generated frame costs more than 90% of its slot here. A machine where generation does not pay is never slowed.
     */
    static final long[] PLANNED = new long[5];
    static long idleCalls;
    static long early;
    static long idlePresents;

    static long window;

    static int planned(double interval) {
        probing = false;
        int n = plannedRaw(interval);
        // With a frame cap, generated frames are shown in the limiter's wait, between this real present and the next
        // slot (no present points there). Evenly spaced frames must all fit in it: plan only as many as do.
        if (n > 1 && !probing && ee.vance.antimatter.frame.Metronome.pacedThisFrame() && ee.vance.antimatter.frame.Metronome.period() > 0) {
            long nextSlot = ee.vance.antimatter.frame.Metronome.lastDeadline() + ee.vance.antimatter.frame.Metronome.period();
            long now = System.nanoTime();
            while (n > 1 && now + (long) (interval * (n - 1) / n + costNs) > nextSlot) {
                n /= 2;
                window++;
            }
        }
        PLANNED[Math.min(4, n)]++;
        return n;
    }

    private static int plannedRaw(double interval) {
        int n = n();
        while (n > 1 && costNs > 0.9 * interval / n) {
            n /= 2;
        }
        if (n < n()) {
            reduced++;
            // Keep measuring: one generated frame every half second, so a cost that drops (warm caches, a lighter
            // scene) brings the multiplier back.
            long now = System.nanoTime();
            if (n == 1 && now - lastProbe > 500_000_000L) {
                lastProbe = now;
                n = 2;
                probing = true; // a measurement: it is planned even if it does not fit evenly
            }
        }
        return n;
    }

    private static long lastProbe;
    private static boolean probing;
    private static int warm;

    private static void noteCost(long cpuNs) {
        if (warm < 3) {
            warm++; // the first frames pay for shader compiles and first uses
            if (warm == 3) {
                GPU = new GpuSpan(); // the GPU average starts after them too
            }
            return;
        }
        double c = cpuNs;
        if (GPU.samples() > 10) {
            c = Math.max(c, GPU.avgNs());
        }
        // Median of the last 16: one slow swap must not switch generation off.
        COSTS[costN++ % COSTS.length] = c;
        int k = Math.min(costN, COSTS.length);
        double[] sorted = java.util.Arrays.copyOf(COSTS, k);
        java.util.Arrays.sort(sorted);
        costNs = sorted[k / 2];
    }

    private static final double[] COSTS = new double[16];
    private static int costN;

    // Idle: frame generation is on but cannot show anything here, so it captures nothing and costs nothing. Checked
    // every frame; while idle it looks again every 5 s.
    private static boolean idle;
    private static String idleWhy = "";
    private static long idleUntil;
    private static long winStart;
    private static long winPlanned;
    private static long winShown;

    /** Generating this session and not idle: the frames are worth capturing. */
    public static boolean working() {
        return active() && !idle;
    }

    /**
     * Once per real frame: idle when real frames already reach the display's refresh rate (nothing to add), or when
     * most planned frames found no moment to be shown (uncapped and too few present points: the next real frame
     * always came first). Both leave only the capture cost, so step aside and try again later.
     */
    private static void checkIdle(long now) {
        if (idle) {
            if (now < idleUntil) {
                return;
            }
            idle = false;
            winStart = now;
            winPlanned = winShown = 0;
        }
        int hz = Config.framegenRefreshHz > 0 ? Config.framegenRefreshHz : ee.vance.antimatter.machine.Machine.refreshHz;
        double iv = FrameTimeline.interval();
        if (hz > 0 && iv > 0 && 1e9 / iv >= 0.95 * hz) {
            goIdle(now, String.format(Locale.ROOT, "real frames already at the display's %d Hz", hz));
            return;
        }
        if (winStart == 0) {
            winStart = now;
        }
        if (now - winStart > 2_000_000_000L) {
            if (winPlanned >= 10 && winShown < 0.25 * winPlanned) {
                goIdle(now, String.format(Locale.ROOT, "only %d of %d planned frames found a moment to be shown (no frame cap, few present points)",
                        winShown, winPlanned));
            }
            winStart = now;
            winPlanned = winShown = 0;
        }
    }

    private static void goIdle(long now, String why) {
        idle = true;
        idleWhy = why;
        idleUntil = now + 5_000_000_000L;
        idleSpells++;
        dropQueue();
        cur = -1;
        prev = -1;
    }

    static long idleSpells;

    /** Shown frames per real frame: 1, 2 or 4. */
    static int n() {
        return switch (Config.framegenMode) {
            case "2x" -> 2;
            case "4x" -> 4;
            default -> 1;
        };
    }

    static boolean interpolate() {
        return "interpolate".equals(Config.framegenMethod);
    }

    static boolean useCompute() {
        return FgGl.compute && !"fragment".equals(Config.framegenPath);
    }

    private static boolean ensureInit() {
        if (init) {
            return usable;
        }
        init = true;
        try {
            String why = FgGl.init();
            if (why != null) {
                state = "off: " + why;
                Guard.disable(Feature.FRAMEGEN, why);
                return false;
            }
            Minecraft mc = Minecraft.getInstance();
            RenderTarget t = mc.getMainRenderTarget();
            FgGl.ensure(t.width, t.height);
            String bad = FgSelfTest.run();
            if (bad != null) {
                state = "off: self-test failed: " + bad;
                Log.info("Frame generation is off: the self-test failed on this driver: " + bad);
                Guard.disable(Feature.FRAMEGEN, "self-test failed");
                return false;
            }
            usable = true;
            state = "self-test passed, " + (FgGl.compute ? "GL 4.3 compute and GL 3.3 fragment paths" : "GL 3.3 fragment path");
            Log.info("Frame generation: " + state + (FgGl.why().isEmpty() ? "" : " (" + FgGl.why() + ")"));
            return true;
        } catch (Throwable t) {
            state = "off: " + t;
            Guard.fail(Feature.FRAMEGEN, t);
            return false;
        }
    }

    // ------------------------------------------------------------------ present thread

    /** The frame being finished could be layered (set by beforeSwap, used at the swap). */
    private static boolean threadLayered;
    /** Since when the present thread got only frames without a world layer (0: it got one). */
    private static long flatSince;

    /** Frames go through the present thread (when it can run here). */
    private static String threadNot() {
        if (!"thread".equals(Config.framegenPresent)) {
            return "framegen.present=" + Config.framegenPresent;
        }
        if (!working()) {
            return idle ? "idle: " + idleWhy : "frame generation off";
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return "no world";
        }
        RenderTarget t = mc.getMainRenderTarget();
        if (FgPresenter.running && (t.width != FgGl.width || t.height != FgGl.height)) {
            return "window resized";
        }
        if (FgPresenter.fault != null) {
            FgPresenter.unavailable = "present thread failed: " + FgPresenter.fault;
            return FgPresenter.unavailable;
        }
        if (FgPresenter.running && flatSince != 0 && System.nanoTime() - flatSince > 2_000_000_000L) {
            return "no layered frames for 2 s (a screen, third person, a shader pack): nothing to generate from";
        }
        if (FgPresenter.running && System.nanoTime() - FgPresenter.heartbeat > 1_000_000_000L) {
            FgPresenter.unavailable = "the present thread stalled for a second";
            return FgPresenter.unavailable;
        }
        if (FgPresenter.running && FgPresenter.starved(System.nanoTime())) {
            FgPresenter.unavailable = "no frame reached the screen for a second";
            return FgPresenter.unavailable;
        }
        return null;
    }

    /**
     * RenderSystem.flipFrame, in place of glfwSwapBuffers: false while the present thread owns the window (this frame
     * is handed to it instead). Stops the present thread first when it should not run any more (the swap then shows
     * this frame as usual).
     */
    public static boolean swapGate() {
        if (!FgPresenter.running) {
            return true;
        }
        try {
            Minecraft mc = Minecraft.getInstance();
            int mainFbo = mc.getMainRenderTarget().frameBufferId;
            String why = threadNot();
            if (why != null) {
                FgPresenter.stop(mainFbo, why);
                capturing = -1;
                threadLayered = false;
                return true;
            }
            handOver(mc, mainFbo);
            return false;
        } catch (Throwable t) {
            FgPresenter.unavailable = "hand-over failed: " + t;
            try {
                FgPresenter.stop(Minecraft.getInstance().getMainRenderTarget().frameBufferId, FgPresenter.unavailable);
            } catch (Throwable ignored) {
                // the swap below still shows the frame
            }
            fail(t);
            return true;
        }
    }

    /** This real frame to the present thread: its finished image (and its world layer when it was captured). */
    private static void handOver(Minecraft mc, int mainFbo) {
        int slot = capturing;
        capturing = -1;
        boolean world = slot >= 0 && threadLayered;
        threadLayered = false;
        if (world) {
            flatSince = 0;
        } else if (flatSince == 0) {
            flatSince = System.nanoTime();
        }
        if (slot < 0) {
            slot = FgPresenter.acquire();
            if (slot < 0) {
                return;
            }
        }
        Slot s = SLOTS[slot];
        FgGl.captureFinal(slot, mainFbo);
        s.valid = world;
        if (world) {
            s.vignette = Layering.vignette;
            System.arraycopy(Layering.VIGNETTE_COLOR, 0, s.vigColor, 0, 3);
            s.vigTex = Layering.vignetteTexture;
        }
        long now = System.nanoTime();
        int hz = Config.framegenRefreshHz > 0 ? Config.framegenRefreshHz : ee.vance.antimatter.machine.Machine.refreshHz;
        FgPresenter.refreshNs = hz > 0 ? 1_000_000_000L / hz : 0;
        FgPresenter.vsync = mc.options.enableVsync().get();
        FgPresenter.mult = n();
        FgPresenter.interp = interpolate();
        float[] a = Drc.predictedPlayerAngles(now);
        if (a != null) {
            FgPresenter.angles(a[0], a[1], now);
        }
        FgPresenter.publish(slot);
        realShown++;
        if (now - lastLog > 10_000_000_000L) {
            // In the game log too, so that a report without the command shows the cadence.
            lastLog = now;
            for (String l : FgPresenter.lines()) {
                Log.info("Frame generation: " + l.trim());
            }
        }
    }

    private static long lastLog;

    private static long lastLook;

    /**
     * While the present thread runs, wherever the render thread waits or loops (present points, the frame limiter,
     * the GPU queue cap): poll input (deferred like the display-rate camera's points, only cursor motion goes through)
     * at most once a millisecond and publish the player's predicted look for the next generated frames.
     */
    public static void lookInput(long now) {
        if (!FgPresenter.running || now - lastLook < 1_000_000L) {
            return;
        }
        lastLook = now;
        try {
            Drc.pollDeferred(Minecraft.getInstance().getWindow().getWindow());
            float[] a = Drc.predictedPlayerAngles(now);
            if (a != null) {
                FgPresenter.angles(a[0], a[1], now);
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** The game is closing: the window goes back to the render thread. */
    public static void shutdown() {
        if (Feature.FRAMEGEN.on()) {
            for (String l : lines()) {
                Log.info("Frame generation at exit: " + l.trim());
            }
        }
        if (FgPresenter.running) {
            FgPresenter.stop(0, "game closing");
        }
        try {
            FgGl.Glx.close();
        } catch (Throwable ignored) {
            // closing anyway
        }
    }

    // ------------------------------------------------------------------ capture

    /** LevelRenderer.renderEntity: this entity is drawn this frame at {@code pt}, camera at (cx, cy, cz). */
    public static void onEntity(Entity e, double cx, double cy, double cz, float pt) {
        if (!active()) {
            return;
        }
        try {
            double lx = e.xo + (e.getX() - e.xo) * pt;
            double ly = e.yo + (e.getY() - e.yo) * pt;
            double lz = e.zo + (e.getZ() - e.zo) * pt;
            AABB bb = e.getBoundingBox().move(lx - e.getX(), ly - e.getY(), lz - e.getZ()).inflate(0.2, 0.1, 0.2);
            double tps = 20.0;
            if (boxes.remaining() < 9) {
                FloatBuffer bigger = MemoryUtil.memAllocFloat(boxes.capacity() * 2);
                boxes.flip();
                bigger.put(boxes);
                MemoryUtil.memFree(boxes);
                boxes = bigger;
            }
            boxes.put((float) (bb.minX - cx)).put((float) (bb.minY - cy)).put((float) (bb.minZ - cz));
            boxes.put((float) (bb.maxX - cx)).put((float) (bb.maxY - cy)).put((float) (bb.maxZ - cz));
            boxes.put((float) ((e.getX() - e.xo) * tps)).put((float) ((e.getY() - e.yo) * tps)).put((float) ((e.getZ() - e.zo) * tps));
            boxCount++;
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** From the display-rate camera's split: the world is finished, the HUD comes next. */
    public static void onSplit(Matrix4f projection, RenderTarget main, int depthTex) {
        if (!active() || idle) {
            resetBoxes();
            return;
        }
        try {
            if (!ensureInit()) {
                return;
            }
            if (FgPresenter.running && (main.width != FgGl.width || main.height != FgGl.height)) {
                return; // the present thread stops at the swap, the targets follow the new size next frame
            }
            FgGl.ensure(main.width, main.height);
            int slot;
            if (FgPresenter.running) {
                slot = FgPresenter.acquire();
                if (slot < 0) {
                    return;
                }
            } else {
                // A slot the queue does not still show from (the newest and the one before stay).
                slot = 0;
                while (slot == cur || slot == prev) {
                    slot++;
                }
            }
            Slot s = SLOTS[slot];
            Minecraft mc = Minecraft.getInstance();
            Camera cam = mc.gameRenderer.getMainCamera();
            s.cam.x = cam.getPosition().x;
            s.cam.y = cam.getPosition().y;
            s.cam.z = cam.getPosition().z;
            s.cam.yaw = cam.getYRot();
            s.cam.pitch = cam.getXRot();
            s.cam.roll = cam.getRoll();
            s.cam.projection.set(projection);
            s.cam.time = Feature.MSF_CLOCK.on() ? MotionClock.lastSample() : FrameTimeline.begin();
            s.playerYaw = mc.player.getYRot();
            s.playerPitch = mc.player.getXRot();
            s.valid = false;
            FgGl.captureWorld(slot, main.frameBufferId, depthTex);
            Matrix4f m = s.cam.viewProjection(new Matrix4f());
            boxes.flip();
            FgGl.captureEntities(slot, m, new Matrix4f(m).invert(), boxes, boxCount);
            capturing = slot;
        } catch (Throwable t) {
            fail(t);
        } finally {
            resetBoxes();
        }
    }

    private static void resetBoxes() {
        boxes.clear();
        boxCount = 0;
    }

    /**
     * Right before the real swap (layered frame finished, late latch done). Keeps the finished frame; with
     * interpolation, replaces what this swap shows by the first in-between frame. Returns the yaw and pitch this swap
     * shows when it changed it (else null).
     */
    public static float[] beforeSwap(boolean layered, int mainFbo) {
        if (!active()) {
            clear();
            return null;
        }
        try {
            // Starts on a layered frame (one it can generate from), takes over from the next swap on.
            if (!FgPresenter.running && FgPresenter.unavailable == null && layered && capturing >= 0 && threadNot() == null) {
                dropQueue();
                cur = -1;
                prev = -1;
                flatSince = 0;
                FgPresenter.start(Minecraft.getInstance().getWindow().getWindow(), capturing);
            }
            if (FgPresenter.running) {
                threadLayered = layered;
                return null; // handed over at the swap
            }
            int slot = capturing;
            capturing = -1;
            if (slot < 0 || !layered) {
                // nothing new to show from: this frame shows as is, the queue from older frames is dropped
                dropQueue();
                cur = -1;
                prev = -1;
                return null;
            }
            Slot s = SLOTS[slot];
            FgGl.captureFinal(slot, mainFbo);
            s.vignette = Layering.vignette;
            System.arraycopy(Layering.VIGNETTE_COLOR, 0, s.vigColor, 0, 3);
            s.vigTex = Layering.vignetteTexture;
            s.valid = true;
            dropQueue();
            prev = cur;
            cur = slot;
            int n = interpolate() && prev >= 0 && SLOTS[prev].valid ? planned(interval()) : 1;
            if (n > 1) {
                long now = System.nanoTime();
                double interval = interval();
                Slot a = SLOTS[prev];
                long content = FgMath.contentInterpolated(a.cam.time, s.cam.time, 1, n);
                FgMath.Cam c = FgMath.at(a.cam, s.cam, content, new FgMath.Cam());
                long g0 = System.nanoTime();
                generate(true, prev, cur, 1f - 1f / n, 1f / n, c, content, useCompute(), 0);
                genNs += System.nanoTime() - g0;
                noteCost(System.nanoTime() - g0);
                generated++;
                for (int i = 2; i < n; i++) {
                    QUEUE.add(new Entry(now + (long) (interval * (i - 1) / n), false, i, n,
                            FgMath.contentInterpolated(a.cam.time, s.cam.time, i, n), prev, cur));
                    winPlanned++;
                }
                QUEUE.add(new Entry(now + (long) (interval * (n - 1) / n), true, n, n, s.cam.time, prev, cur));
                armed = true;
                return new float[]{c.yaw, c.pitch, 3};
            }
            return null;
        } catch (Throwable t) {
            fail(t);
            return null;
        }
    }

    /** Right after the real swap returned. Extrapolation: plans the generated frames until the next real one. */
    public static void afterSwap(long now) {
        // Entity boxes belong to one frame: a frame without a split (a screen open, a step-aside) must not leave its
        // boxes for the next split (they piled up for as long as a menu stayed open).
        resetBoxes();
        if (!active()) {
            return;
        }
        checkIdle(now);
        if (idle || cur < 0 || FgPresenter.running) {
            return;
        }
        try {
            Slot s = SLOTS[cur];
            s.present = now;
            realShown++;
            if (!interpolate()) {
                int n = planned(interval());
                for (long due : FgMath.slots(now, interval(), n)) {
                    QUEUE.add(new Entry(due, false, 0, n, FgMath.contentExtrapolated(s.cam.time, now, due), prev, cur));
                    winPlanned++;
                }
                armed = !QUEUE.isEmpty();
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    private static double interval() {
        double iv = FrameTimeline.interval();
        return iv > 0 ? iv : 16_666_666.0;
    }

    // ------------------------------------------------------------------ presenting

    /** A present point inside a long CPU loop. */
    public static void point() {
        service(System.nanoTime(), true);
    }

    /** Start of a real frame (runTick head). */
    public static void frameBegin() {
        if (!armed) {
            return;
        }
        service(System.nanoTime(), true);
    }

    /** Inside the frame limiter's wait, until {@code deadline}: presents what falls due before it, on time. */
    public static void idle(long deadline) {
        idleCalls++;
        if (FgPresenter.running) {
            // The present thread shows the frames; keep its look input fresh through the wait.
            long end = deadline - 500_000L;
            for (long now = System.nanoTime(); now < end; now = System.nanoTime()) {
                lookInput(now);
                ee.vance.antimatter.frame.Waiter.until(Math.min(end, now + 1_000_000L), null);
            }
            return;
        }
        if (!armed) {
            return;
        }
        while (!QUEUE.isEmpty()) {
            long due = QUEUE.peek().due;
            // The last moment a frame fits before the next real frame starts.
            long latest = deadline - (long) costNs - 1_000_000L;
            if (due >= latest) {
                if (latest <= System.nanoTime()) {
                    return;
                }
                // Due only after the next real frame starts, which has no present points to show it then: show it at
                // the end of this wait instead (its content follows the time it is really shown).
                due = latest;
                early++;
            }
            ee.vance.antimatter.frame.Waiter.until(due, null);
            idlePresents++;
            service(Math.max(System.nanoTime(), QUEUE.peek().due), true);
        }
    }

    private static void service(long now, boolean poll) {
        if (QUEUE.isEmpty()) {
            armed = false;
            return;
        }
        Entry e = QUEUE.peek();
        if (e.due > now) {
            return;
        }
        QUEUE.poll();
        // Late by a whole slot or more: show only the newest due frame (an older one would run backwards).
        while (!QUEUE.isEmpty() && QUEUE.peek().due <= now) {
            if (e.real) {
                realLate++;
            } else {
                late++;
            }
            e = QUEUE.poll();
        }
        present(e, now, poll);
        armed = !QUEUE.isEmpty();
    }

    private static void present(Entry e, long now, boolean poll) {
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen != null || mc.getOverlay() != null || ee.vance.antimatter.present.DirectPresent.active || Layering.active) {
                dropQueue();
                return;
            }
            long window = mc.getWindow().getWindow();
            if (poll) {
                Drc.pollDeferred(window);
            }
            long t0 = System.nanoTime();
            float yaw;
            float pitch;
            byte kind;
            if (e.real) {
                FgGl.showFinal(e.slotB, 0);
                Slot b = SLOTS[e.slotB];
                yaw = b.cam.yaw;
                pitch = b.cam.pitch;
                kind = 4;
            } else {
                if (e.i == 0 && SLOTS[e.slotB].present != 0) {
                    // Extrapolation: the content belongs to the moment this frame is really shown.
                    Slot b = SLOTS[e.slotB];
                    e = new Entry(e.due, false, 0, e.n, FgMath.contentExtrapolated(b.cam.time, b.present, System.nanoTime()), e.slotA, e.slotB);
                }
                FgMath.Cam c = target(e);
                boolean interp = e.i > 0;
                float wb = interp ? (float) e.i / e.n : 1f;
                generate(interp, e.slotA, e.slotB, interp ? 1f - wb : 0f, interp ? wb : 1f, c, e.content, useCompute(), 0);
                yaw = c.yaw;
                pitch = c.pitch;
                kind = 3;
                generated++;
                winShown++;
            }
            GLFW.glfwSwapBuffers(window);
            long done = System.nanoTime();
            if (!e.real) {
                genNs += done - t0;
                noteCost(done - t0);
            }
            Drc.externalPresent(done, e.real ? done : t0, yaw, pitch, kind);
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Target camera of a queued generated frame. */
    private static FgMath.Cam target(Entry e) {
        Slot b = SLOTS[e.slotB];
        FgMath.Cam c = new FgMath.Cam();
        if (e.slotA >= 0 && SLOTS[e.slotA].valid) {
            FgMath.at(SLOTS[e.slotA].cam, b.cam, e.content, c);
        } else {
            c.set(b.cam);
            c.time = e.content;
        }
        if (e.i == 0) {
            // Extrapolation: the camera turns with the newest mouse motion (the display-rate camera's look model).
            float[] now = Drc.predictedPlayerAngles(System.nanoTime());
            if (now != null) {
                c.yaw = b.cam.yaw + (now[0] - b.playerYaw);
                c.pitch = Math.max(-90f, Math.min(90f, b.cam.pitch + (now[1] - b.playerPitch)));
            }
        }
        return c;
    }

    /**
     * One generated frame into {@code targetFbo}: source A (older) and B (newer) reprojected to {@code camera} at
     * {@code content}, combined with weights (extrapolation: B only, A fills its holes), the HUD of the HUD frame on top.
     */
    static void generate(boolean interpolate, int slotA, int slotB, float weightA, float weightB, FgMath.Cam camera,
                         long content, boolean compute, int targetFbo) {
        boolean timed = Thread.currentThread() != FgGl.presentThread; // the GPU timer belongs to the render context
        if (timed) {
            GPU.begin();
        }
        Matrix4f mt = camera.viewProjection(new Matrix4f());
        boolean haveA = slotA >= 0 && SLOTS[slotA].valid;
        // Source 0 = B (the newer, primary), source 1 = A.
        reprojectFrom(0, slotB, camera, mt, content, compute);
        if (haveA) {
            reprojectFrom(1, slotA, camera, mt, content, compute);
        }
        int hud = interpolate && haveA ? slotA : slotB;
        Slot h = SLOTS[hud];
        boolean count = (++genCount & 3) == 0;
        float w0 = weightB;
        float w1 = haveA ? (interpolate ? weightA : 0f) : -1f;
        FgGl.combine(targetFbo, w0, w1, hud, h.vignette, h.vigColor, h.vigTex, count);
        long holes = FgGl.holes();
        if (holes >= 0) {
            double f = holes / (double) (FgGl.width * FgGl.height);
            holePixels += holes;
            holeSamples++;
            holeMax = Math.max(holeMax, f);
        }
        if (timed) {
            GPU.end();
        }
    }

    private static void reprojectFrom(int s, int slot, FgMath.Cam target, Matrix4f mt, long content, boolean compute) {
        Slot src = SLOTS[slot];
        Matrix4f invMs = src.cam.viewProjection(new Matrix4f()).invert();
        float[] dcam = {(float) (src.cam.x - target.x), (float) (src.cam.y - target.y), (float) (src.cam.z - target.z),
                (float) ((content - src.cam.time) / 1e9)};
        FgGl.reproject(s, slot, invMs, mt, dcam, compute);
    }

    private static void dropQueue() {
        for (Entry e : QUEUE) {
            if (!e.real) {
                missed++;
            }
        }
        QUEUE.clear();
        armed = false;
    }

    /** A replaced drawable invalidates both queued frames and their source images. */
    public static void windowChanged() {
        clear();
    }

    private static void clear() {
        if (!QUEUE.isEmpty()) {
            QUEUE.clear();
        }
        armed = false;
        cur = -1;
        prev = -1;
        capturing = -1;
        resetBoxes();
    }

    private static void fail(Throwable t) {
        clear();
        Guard.fail(Feature.FRAMEGEN, t);
    }

    // ------------------------------------------------------------------ stats

    public static void resetStats() {
        realShown = generated = late = realLate = missed = genNs = holePixels = holeSamples = reduced = idleSpells = 0;
        java.util.Arrays.fill(PLANNED, 0);
        idleCalls = idlePresents = early = window = 0;
        holeMax = 0;
        startNs = System.nanoTime();
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        double s = Math.max(1e-9, (System.nanoTime() - startNs) / 1e9);
        out.add(String.format(Locale.ROOT, "Frame generation: %s, %s, %s path; %s", Feature.FRAMEGEN.on() ? "on" : "off",
                n() + "x " + (interpolate() ? "interpolate" : "extrapolate"), useCompute() ? "compute (GL 4.3)" : "fragment (GL 3.3)", state));
        out.addAll(FgPresenter.lines());
        if (idle) {
            out.add("Idle (nothing captured, no cost): " + idleWhy + "; looks again in " + Math.max(0, (idleUntil - System.nanoTime()) / 1_000_000_000L) + " s");
        }
        out.add(String.format(Locale.ROOT, "Real %.1f FPS, shown %.1f FPS (%.1f generated per second)", realShown / s,
                (realShown + generated) / s, generated / s));
        out.add(String.format(Locale.ROOT, "Generated frame: %.2f ms CPU, %.2f ms GPU (timer queries%s)", generated == 0 ? 0 : genNs / 1e6 / generated,
                GPU.avgNs() / 1e6, GPU.supported() ? "" : ", none here"));
        out.add(String.format(Locale.ROOT, "Added latency: %s", interpolate()
                ? String.format(Locale.ROOT, "about %.1f ms (real frames are shown %d/%d of a real frame late)", interval() / 1e6 * (n() - 1) / n(), n() - 1, n())
                : "none (extrapolated frames show the newest mouse motion)"));
        out.add(String.format(Locale.ROOT, "Disocclusion: %.2f%% of the screen on average, %.2f%% at most (%d frames counted)",
                holeSamples == 0 ? 0 : 100.0 * holePixels / holeSamples / Math.max(1, FgGl.width * FgGl.height), 100 * holeMax, holeSamples));
        out.add(String.format(Locale.ROOT, "Shown late and skipped: %d generated, %d real; dropped when a real frame came first: %d", late, realLate, missed));
        out.add(String.format(Locale.ROOT, "Cost check: a generated frame costs %.2f ms here, real frames every %.2f ms; multiplier lowered on %d real frames",
                costNs / 1e6, interval() / 1e6, reduced));
        return out;
    }
}
