package ee.vance.antimatter.lane;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.device.SurfaceException;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.frame.FrameHooks;
import ee.vance.antimatter.modern.Crowd;
import ee.vance.antimatter.modern.Fog;
import ee.vance.antimatter.modern.GuiText;
import ee.vance.antimatter.modern.GpuPasses;
import ee.vance.antimatter.modern.Occlusion;
import ee.vance.antimatter.modern.QueueTimes;
import ee.vance.antimatter.modern.Waits;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.TransientBlockRenderState;
import net.minecraft.client.particle.QuadParticleGroup;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.SimpleGizmoCollector;
import net.minecraft.util.Util;
import net.minecraft.world.level.GameType;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.locks.LockSupport;

/**
 * The two halves of a frame at the same time ({@code frame.lane}). The game reads the world into state objects and then
 * draws from them, one after the other on one thread. Here the drawing half (recording the commands, sending them,
 * showing the picture) runs on a thread of its own, and the game thread already ticks and reads the next frame.
 *
 * <p>What both halves use exists twice: the state objects change places at every hand-over, a few lists are copied then.
 * Whatever else the game thread wants from the drawing side (a new texture, another world, new resources) makes it wait
 * for the running picture first ({@link #join}), and in menus without a world, while loading and with shader packs the
 * game's own order stays as it is.
 *
 * <p>No picture waits in line: the game thread starts to read the next one only so early that it is done when the
 * drawing thread is (what the mouse and keys did until then is in it).
 */
public final class Lane {
    /** How far the drawing half is: everything is written that comes from entities, particles and texts; its lists of land are made; rain and snow are written. */
    public static final int FEATURES = 1, LISTS = 2, RAIN = 3, DONE = 4;
    private static final long SLACK = 25_000L;

    private static Thread game;
    private static Worker worker;
    private static volatile boolean busy;
    private static volatile int stage;
    private static volatile Thread waiting;
    private static Throwable error;

    /** The state the drawing half uses; null: the same as the reading half's. */
    private static GameRenderState drawing, spare;
    private static boolean outline, odd;
    private static GameType mode;
    /** The sections in view as they were at the hand-over. */
    private static final ObjectArrayList<RenderSection> VISIBLE = new ObjectArrayList<>(), NEAR = new ObjectArrayList<>();
    private static boolean picked = true;
    /** What the game thread noted down for the drawing side's own lists meanwhile, and the other way round. */
    private static final List<SimpleGizmoCollector.GizmoInstance> GIZMOS = new ArrayList<>();
    private static final List<TransientBlockRenderState> BLOCKS = new ArrayList<>();
    private static final List<Runnable> LATER = new ArrayList<>(), FIRST = new ArrayList<>();

    private static final List<Runnable> BEFORE = new ArrayList<>();

    private static long submitted, presented, start, drawNs;
    private static double emaDraw, emaRead;
    private static long readFrom;
    private static boolean timing, shown, active;
    /** The game's clock when the picture now being drawn was handed over (a check that compares pictures sets the clock by it). */
    public static volatile long handed;
    /** From the last look at mouse and keys until the picture with them is handed to the screen. */
    private static long input;

    private Lane() {
    }

    // ---------------------------------------------------------------- the drawing thread

    private static final class Worker extends Thread {
        Worker() {
            super("Antimatter Draw");
            setDaemon(true);
            setPriority(Thread.MAX_PRIORITY);
        }

        volatile boolean parked;

        @Override
        public void run() {
            Minecraft mc = Minecraft.getInstance();
            while (true) {
                long t = System.nanoTime();
                while (!busy) {
                    if (idle(System.nanoTime() - t)) continue;
                    parked = true;
                    if (!busy) LockSupport.park(this);
                    parked = false;
                }
                wake = slow(wake, System.nanoTime() - start);
                try {
                    draw(mc);
                } catch (Throwable e) {
                    error = e;
                }
                drawNs = System.nanoTime() - start;
                stage = DONE;
                busy = false;
                Thread w = waiting;
                if (w != null) LockSupport.unpark(w);
            }
        }
    }

    /**
     * The first moment of a wait is spun, then it is better to sleep and be woken. Never Thread.yield here: it gives the
     * core to a worker of the lowest class (ThreadHygiene), and Linux takes it back only at the next clock tick, 4 ms later.
     */
    private static boolean idle(long since) {
        if (since > 20_000L) return false;
        Thread.onSpinWait();
        return true;
    }

    /** Whether this is the drawing thread. */
    public static boolean here() {
        return Thread.currentThread() == worker;
    }

    /** Whether a picture is being drawn right now while the game thread goes on. */
    public static boolean running() {
        return busy && !here();
    }

    /** The second half of the game's own renderFrame. */
    private static void draw(Minecraft mc) {
        if (!mc.windowSurface.isAcquired()) {
            try {
                long t = System.nanoTime();
                mc.windowSurface.acquireNextTexture();
                Waits.add(t);
            } catch (SurfaceException e) {
                Log.info("No picture from the window's surface: " + e.getMessage());
                mc.surfaceIsInvalid = true;
                mc.windowSurfaceNeedsReconfiguring = true;
            }
        }
        QueueTimes.begun(input);
        if (timing) FrameHooks.gpuBegin();
        for (int i = 0; i < FIRST.size(); i++) FIRST.get(i).run();
        FIRST.clear();
        try (Gizmos.TemporaryCollection ignored = mc.levelRenderer.collectPerFrameRenderThreadGizmos()) {
            mc.gameRenderer.render();
        }
        shown = mc.windowSurface.isAcquired();
        if (shown) {
            GpuTextureView picture = mc.gameRenderer.mainRenderTarget().getColorTextureView();
            mc.windowSurface.blitFromTexture(RenderSystem.getDevice().createCommandEncoder(), picture);
        }
        submitted = System.nanoTime();
        if (timing) FrameHooks.gpuEnd();
        RenderSystem.getDevice().createCommandEncoder().submit();
        if (shown) {
            long t = System.nanoTime();
            mc.windowSurface.present();
            Waits.add(t);
        }
        presented = System.nanoTime();
        RenderSystem.getDynamicUniforms().reset();
        mc.levelRenderer.endFrame();
    }

    /** From the drawing thread: so far is this picture. */
    public static void reached(int s) {
        if (here()) {
            stage = s;
            Thread w = waiting;
            if (w != null) LockSupport.unpark(w);
        }
    }

    /** From the drawing thread: runs on the game thread once this picture is done. Elsewhere at once. */
    public static void later(Runnable r) {
        if (here()) LATER.add(r);
        else r.run();
    }

    /** From the game thread, for work with the graphics card that belongs before the next picture. */
    public static void first(Runnable r) {
        if (drawing == null) {
            r.run();
            return;
        }
        BEFORE.add(r);
    }

    // ---------------------------------------------------------------- the game thread

    /** The game thread waits until the running picture is finished, because it is about to touch what that uses. */
    public static void join() {
        if (!busy || quiet || Thread.currentThread() != game) return;
        if (busy) hold(0); // an error of the drawing thread is told where the game draws, not here
    }

    private static boolean quiet;

    /** Something that would make the game thread wait, where it need not. */
    public static <T> T unasked(java.util.function.Supplier<T> s) {
        if (!parted) return s.get();
        quiet = true;
        try {
            return s.get();
        } finally {
            quiet = false;
        }
    }

    /** The game thread waits until the running picture is as far as that. */
    public static void await(int s) {
        if (busy && stage < s && Thread.currentThread() == game) hold(s);
    }

    private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");

    private static void hold(int s) {
        long t = System.nanoTime();
        waiting = game;
        try {
            while (busy && (s == 0 || stage < s)) {
                if (idle(System.nanoTime() - t)) continue;
                LockSupport.parkNanos(Lane.class, 1_000_000L);
                // Showing a picture may send the window a message, which only its own thread, this one, lets through.
                if (WINDOWS && System.nanoTime() - t > 2_000_000L) org.lwjgl.sdl.SDLEvents.SDL_PumpEvents();
            }
        } finally {
            waiting = null;
        }
    }

    private static void finish() {
        if (busy) hold(0);
        Throwable e = error;
        if (e != null) {
            error = null;
            Guard.fail(Feature.FRAME_LANE, e);
            if (!tidy(Minecraft.getInstance(), e)) throw sneak(e);
        }
        if (!LATER.isEmpty()) {
            Runnable[] all = LATER.toArray(Runnable[]::new);
            LATER.clear();
            for (Runnable r : all) r.run();
        }
    }

    /**
     * A picture broke off on the drawing thread. The game would end with a report here. It gets one more chance: what
     * lies open is closed, and from the next picture on everything is drawn on the game thread, as without us. If the
     * fault is the game's own (or a resource pack's), it comes again there and is reported there.
     */
    private static boolean tidy(Minecraft mc, Throwable why) {
        try {
            FrontendCommandEncoder encoder = (FrontendCommandEncoder) RenderSystem.getDevice().createCommandEncoder();
            if (encoder.isInRenderPass()) encoder.submitRenderPass();
            RenderSystem.getModelViewStack().clear();
            RenderSystem.isRenderingLevel = false;
            GameRenderer gr = mc.gameRenderer;
            gr.useUiLightmap = false;
            var features = gr.featureRenderDispatcher().preparedFrame;
            if (features.context != null) features.close();
            gr.guiRenderer.vertexBuffer.endDraw();
            gr.guiRenderer.draws.clear();
            gr.guiRenderer.firstDrawIndexAfterBlur = Integer.MAX_VALUE;
            mc.levelRenderer.targets.clear();
            Crowd.copied();
            boolean open = mc.windowSurface.isAcquired();
            if (open) {
                try {
                    mc.windowSurface.blitFromTexture(encoder, gr.mainRenderTarget().getColorTextureView());
                } catch (IllegalStateException copied) {
                    // it was already
                }
            }
            encoder.submit();
            if (open) mc.windowSurface.present();
            RenderSystem.getDynamicUniforms().reset();
            mc.levelRenderer.endFrame();
            submitted = presented = System.nanoTime();
            return true;
        } catch (Throwable t) {
            why.addSuppressed(t);
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException sneak(Throwable e) throws T {
        throw (T) e;
    }

    /** Whether a picture of ours is being drawn or was the last one: its marks are not reported yet. */
    private static boolean unreported;

    private static void report() {
        if (!unreported) return;
        unreported = false;
        double d = drawNs;
        emaDraw = emaDraw == 0 ? d : emaDraw + 0.1 * (Math.min(d, emaDraw * 2) - emaDraw);
        FrameHooks.drawn(submitted, presented);
    }

    private static Boolean vulkan;

    private static boolean vulkan() {
        if (vulkan == null) vulkan = Occlusion.vulkan() && !com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().vendorName().toLowerCase(java.util.Locale.ROOT).contains("intel"); // nobody has seen it there yet
        return vulkan;
    }

    private static boolean able(Minecraft mc, boolean advance) {
        return Feature.FRAME_LANE.on() && advance && mc.level != null && mc.player != null && mc.gui.overlay() == null && mc.isGameLoadFinished() && vulkan()
                && !mc.surfaceIsInvalid && !mc.windowSurfaceNeedsReconfiguring && !mc.windowSurface.isSuboptimal() && mc.windowSurface.currentConfiguration().isPresent()
                && mc.window.fullscreenRequested == mc.window.fullscreen && !mc.window.isIconified() && !mc.windowSurface.isDXGI()
                && mc.tracyFrameCapture == null && !mc.metricsRecorder.isRecording() && !mc.debugEntries.isCurrentlyEnabled(DebugScreenEntries.GPU_UTILIZATION)
                && !GpuPasses.on && !ee.vance.antimatter.api.ShaderBridge.packActive();
    }

    // ---------------------------------------------------------------- whether two threads are worth it

    /** Handing over takes about 2 us. Where the drawing thread is not woken for this long on average, the cores are taken by something else. */
    private static final long LATE = 60_000L, LEAST = 1_000_000_000L;
    private static double wake;
    private static long since, rest = LEAST;
    private static boolean two = true;
    private static int asked;

    private static double slow(double old, double now) {
        return old == 0 ? now : old + 0.03 * (Math.min(now, old * 3) - old); // a hitch says nothing about the scene
    }

    /**
     * Two threads are never slower as long as the second one gets a core at once: in crowds the average wins, everywhere
     * the slowest frames do. So it is always used, until handing over gets slow. Then one thread draws for a while, each
     * time twice as long, at most half a minute. Changed only between frames.
     */
    private static boolean worth() {
        if ((++asked & 63) != 0) return two;
        long now = System.nanoTime();
        if (since == 0) since = now;
        if (now - since < (two ? LEAST : rest)) return two;
        if (two) {
            if (wake < LATE) {
                if (now - since > 30 * LEAST) rest = LEAST;
                return true;
            }
            rest = Math.min(rest * 2, 30 * LEAST);
        }
        two = !two;
        wake = 0;
        since = now;
        return two;
    }

    private static boolean pack;

    /** Set while the game's renderFrame runs for a frame whose drawing half goes to the other thread. */
    private static boolean parted;

    public static boolean parted() {
        return parted;
    }

    /** At the head of the game's renderFrame: is this frame one for two threads? The patches there leave out what the other one does. */
    public static void begin(Minecraft mc, boolean advance) {
        if (Feature.FRAME_LANE.on() && pack != ee.vance.antimatter.api.ShaderBridge.packActive()) {
            pack = !pack;
            Log.info(pack ? "Frames: a shader pack is on, the game's thread draws" : "Frames: no shader pack any more, drawing has a thread of its own again");
        }
        parted = able(mc, advance) && worth();
        if (!parted) {
            alone(mc);
            return;
        }
        if (worker == null) {
            game = Thread.currentThread();
            worker = new Worker();
            worker.start();
            Log.info("Frames: drawing has a thread of its own");
        }
        active = true;
    }

    /** The world and the interface are read: the picture before has to be finished now. */
    public static void meet() {
        // The end of reading, on one thread as on two.
        Crowd.read();
        Minecraft mc = Minecraft.getInstance();
        long now = System.nanoTime();
        if (!parted) {
            if (readFrom != 0) QueueTimes.begun(readFrom); // both ways count from the same moment
            Fog.look(mc.level, mc.gameRenderer.mainCamera().position());
            GuiText.turn();
            return;
        }
        if (readFrom != 0 && drawing != null) emaRead = emaRead == 0 ? now - readFrom : emaRead + 0.1 * (Math.min(now - readFrom, emaRead * 2) - emaRead);
        finish();
        if (!Feature.FRAME_LANE.on()) { // it broke off: this frame is already the game's own again
            parted = false;
            alone(mc);
        }
        report();
        Fog.look(mc.level, mc.gameRenderer.mainCamera().position()); // after the wait: the picture before asked for it as well
        GuiText.turn();
    }

    /** Everything changes hands: from here on the drawing thread owns what was read. */
    public static void hand(Minecraft mc) {
        GameRenderer gr = mc.gameRenderer;
        GameRenderState state = gr.gameRenderState();
        if (spare == null) spare = new GameRenderState();
        GameRenderState next = spare;
        spare = state;
        outline = gr.shouldRenderBlockOutline();
        mode = mc.gameMode.getPlayerMode();
        odd = !odd;
        next.framerateLimit = state.framerateLimit; // the game reads it once more at the end of the frame
        drawer(mc, state);
        reader(mc, next);
        // Where the grid of sections is moved the game thread must not look into it.
        if (mc.levelRenderer.viewArea() != null) mc.levelRenderer.repositionCamera(state.levelRenderState.cameraRenderState);
        flush(mc);
        timing = FrameHooks.timing();
        submitted = presented = 0;
        input = readFrom;
        unreported = true;
        stage = 0;
        handed = Util.getNanos();
        start = System.nanoTime();
        busy = true;
        if (worker.parked) LockSupport.unpark(worker);
    }

    private static void flush(Minecraft mc) {
        FIRST.addAll(BEFORE);
        BEFORE.clear();
        if (picked) {
            picked = false;
            copy(mc.levelRenderer.visibleSections, VISIBLE);
            copy(mc.levelRenderer.nearbyVisibleSections, NEAR);
        }
        if (!GIZMOS.isEmpty()) {
            mc.levelRenderer.renderThreadGizmos.addTemporaryGizmos(new ArrayList<>(GIZMOS));
            GIZMOS.clear();
        }
        if (!BLOCKS.isEmpty()) {
            for (TransientBlockRenderState b : BLOCKS) mc.levelRenderer.addTransientBlock(b.movingBlockRenderState.blockPos.asLong(), b);
            BLOCKS.clear();
        }
    }

    private static void copy(ObjectArrayList<RenderSection> from, ObjectArrayList<RenderSection> to) {
        int n = from.size(), before = to.size();
        to.size(n);
        System.arraycopy(from.elements(), 0, to.elements(), 0, n);
        if (before > n) java.util.Arrays.fill(to.elements(), n, before, null);
    }

    private static void drawer(Minecraft mc, GameRenderState s) {
        drawing = s;
        ((LaneHolders.Draw) mc.levelRenderer).antimatter$drawFrom(s);
        ((LaneHolders.Draw) mc.gameRenderer.guiRenderer).antimatter$drawFrom(s);
        ((LaneHolders.Draw) mc.gameRenderer.featureRenderDispatcher()).antimatter$drawFrom(s);
    }

    private static void reader(Minecraft mc, GameRenderState s) {
        ((LaneHolders.Read) mc.gameRenderer).antimatter$readInto(s);
        ((LaneHolders.Read) mc.levelExtractor).antimatter$readInto(s);
        ((LaneHolders.Read) mc.gui).antimatter$readInto(s);
    }

    /** Back to one thread and one state object, as the game has it. */
    public static void alone(Minecraft mc) {
        if (drawing == null) return;
        active = false;
        if (Thread.currentThread() != game) throw new IllegalStateException("wrong thread");
        finish();
        report();
        drawer(mc, mc.gameRenderer.gameRenderState());
        flush(mc);
        drawing = null;
        Runnable[] all = FIRST.toArray(Runnable[]::new);
        FIRST.clear();
        for (Runnable r : all) r.run();
        picked = true;
    }

    /**
     * Before the mouse is asked: when the drawing thread still needs longer than reading a frame takes, wait, so that
     * the frame does not lie around finished. True: time went by, new input may be there.
     */
    public static boolean pace() {
        boolean r = hold();
        return r;
    }

    private static boolean hold() {
        if (drawing == null || !busy) {
            readFrom = System.nanoTime();
            return false;
        }
        long t = System.nanoTime(), due = start + (long) (emaDraw - emaRead) - SLACK;
        if (emaRead == 0 || due - t < 5_000L) {
            readFrom = t;
            return false;
        }
        waiting = game;
        try {
            for (long left; busy && (left = due - System.nanoTime()) > 0; ) {
                if (left > 100_000L) LockSupport.parkNanos(Lane.class, left - 70_000L); // the system adds up to 50 us
                else Thread.onSpinWait();
            }
        } finally {
            waiting = null;
        }
        readFrom = System.nanoTime();
        return true;
    }

    /** A picture of the game's own order was shown. */
    public static void presented() {
        if (drawing != null || readFrom == 0) return;
    }

    // ---------------------------------------------------------------- what the patches ask

    /** The state object for whoever asks. */
    public static GameRenderState state(GameRenderState own) {
        return here() ? drawing : own;
    }

    /** True while both halves have lists of their own. */
    public static boolean split() {
        return drawing != null;
    }

    public static boolean outline() {
        return outline;
    }

    public static GameType mode() {
        return mode;
    }

    public static QuadParticleRenderState particles(QuadParticleGroup g) {
        if (!odd) return g.particleTypeRenderState;
        if (g.antimatter$turn == null) g.antimatter$turn = new QuadParticleRenderState();
        return g.antimatter$turn;
    }

    private static final LongOpenHashSet NONE = new LongOpenHashSet(0);

    /** A set the game thread goes on changing. */
    public static LongOpenHashSet copy(LongOpenHashSet live) {
        return !active ? live : live.isEmpty() ? NONE : live.clone();
    }

    /** The chunks the graph waits for, which the drawing half changes. */
    public static LongCollection expected(SectionOcclusionGraph graph, LongCollection live) {
        if (drawing == null || here()) return live;
        synchronized (graph) {
            return live.isEmpty() ? LongArrayList.of() : new LongArrayList(live);
        }
    }

    /** The game picked the sections in view anew. */
    public static void picked() {
        picked = true;
    }

    public static ObjectArrayList<RenderSection> visible(ObjectArrayList<RenderSection> own) {
        return here() ? VISIBLE : own;
    }

    public static ObjectArrayList<RenderSection> near(ObjectArrayList<RenderSection> own) {
        return here() ? NEAR : own;
    }

    public static boolean keep(List<SimpleGizmoCollector.GizmoInstance> g) {
        if (drawing == null || here()) return false;
        GIZMOS.addAll(g);
        return true;
    }

    public static boolean keep(TransientBlockRenderState b) {
        if (drawing == null || !busy || here()) return false;
        BLOCKS.add(b);
        return true;
    }
}
