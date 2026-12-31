package ee.vance.antimatter.probe;

import com.sun.management.GarbageCollectionNotificationInfo;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Render thread stall watchdog (probe.forensics). A freeze that ends in a kill leaves nothing in the log; this names
 * where the render thread stood.
 *
 * <p>One daemon thread wakes once a second and compares a frame counter (one volatile write per frame on the render
 * thread). While frames flow it does nothing else. In a world (the "Loading terrain" screen included; menus without a
 * world and resource reloads are not watched), when no frame has finished for:
 * <ul>
 *   <li>3 s: the render thread's stack, then again every 5 s while it stands (a 20 s freeze shows up several times);</li>
 *   <li>5 s and 30 s: every Antimatter thread's stack, the locks each holds and waits for, the server thread, and any
 *       deadlock the JVM finds;</li>
 *   <li>when frames come back: how long it stood.</li>
 * </ul>
 * Also logged: every GC pause over 500 ms with the heap before and after, and any time this thread itself could not run
 * for over 1.5 s (the whole JVM stood still), so a GC pause is never mistaken for a render thread stall.
 *
 * <p>Driver stalls: the render thread in the same GL or GLFW call on two samples a second apart, 2 s or more into the
 * frame, and {@link StallVerdict} agrees (mostly asleep, not CPU work; window focused and not minimized; not within 10 s
 * of a world join or reload). When frames come back, {@link GpuReset} steps the newest GPU path aside, with the stack.
 */
public final class StallWatch {
    private static final long SEC = 1_000_000_000L;
    private static final long FIRST_STACK_NS = 3 * SEC;
    private static final long DUMP_NS = 5 * SEC;
    private static final long REPEAT_NS = 5 * SEC;
    private static final long SECOND_DUMP_NS = 30 * SEC;
    private static final long LATE_REPEAT_NS = 60 * SEC;
    private static final long DRIVER_STALL_NS = 2 * SEC;
    private static final long GC_LOG_MS = 500;

    /** Frames finished (render thread writes, the watchdog reads). */
    private static volatile long frames;
    /** The current frame began in a world with no resource reload overlay. */
    private static volatile boolean watched;
    private static volatile Thread renderThread;
    private static volatile Thread watcher;
    /** Set by the watchdog after a driver stall; the render thread hands it to GpuReset when frames come back. */
    private static volatile long driverStallNs;
    private static volatile String driverStallCall;
    private static volatile String driverStallStack;
    private static volatile long driverStallCpu;
    private static volatile long driverStallWindow;
    /** Until this System.nanoTime no stall counts as a GPU stall (10 s after a world join or a resource reload). */
    private static volatile long quietUntil;
    private static Object lastLevel;
    private static long lastBeginNs;
    private static boolean resetStatusLogged;
    private static long stalls;
    private static long gcPausesLogged;

    private StallWatch() {
    }

    /** Render thread, frame begin. */
    public static void frameBegin(net.minecraft.client.Minecraft mc) {
        if (!Feature.FORENSICS.on()) {
            return;
        }
        watched = mc.level != null && mc.getOverlay() == null;
        if (watcher == null) {
            renderThread = Thread.currentThread();
            start();
        }
        long now = System.nanoTime();
        long frame = lastBeginNs == 0 ? 0 : now - lastBeginNs;
        lastBeginNs = now;
        if (mc.level != lastLevel || mc.getOverlay() != null) {
            lastLevel = mc.level;
            quietUntil = now + StallVerdict.QUIET_NS; // a world join, dimension change or resource reload: 10 s grace
        }
        if (driverStallNs != 0) {
            long ns = driverStallNs;
            driverStallNs = 0;
            if (minimized(mc)) {
                Log.info("Stall watch: a stall inside the graphics driver not counted as a GPU stall: the window is minimized");
                return;
            }
            // the whole frame: the stall counted at ns, frames came back after frame
            long held = Math.max(ns, frame);
            GpuReset.detected(String.format(Locale.ROOT, "the graphics driver held the render thread %.0f s in %s (on the CPU %.0f%% of the %.1f s it was seen there, window focused)",
                    held / 1e9, driverStallCall, 100.0 * driverStallCpu / Math.max(1, driverStallWindow), driverStallWindow / 1e9), driverStallStack,
                    StallVerdict.hang(held, GpuReset.software()));
        } else if (frame > DRIVER_STALL_NS && watched) {
            String reset = resetStatus();
            if (reset != null) {
                GpuReset.detected("the driver reports a GPU reset (" + reset + ") after a " + Math.round(frame / 1e6) + " ms frame",
                        format(Thread.currentThread().getStackTrace()), true);
            }
        }
    }

    /** Render thread, only when a driver stall is to be counted (one window property read). */
    private static boolean minimized(net.minecraft.client.Minecraft mc) {
        try {
            long w = mc.getWindow().getWindow();
            return org.lwjgl.glfw.GLFW.glfwGetWindowAttrib(w, org.lwjgl.glfw.GLFW.GLFW_ICONIFIED) != 0
                    || mc.getWindow().getWidth() <= 0 || mc.getWindow().getHeight() <= 0;
        } catch (Throwable t) {
            return false;
        }
    }

    /** After a long frame only: the driver's reset status where it reports one (robust contexts), else null. */
    private static String resetStatus() {
        try {
            var caps = org.lwjgl.opengl.GL.getCapabilities();
            if (caps.glGetGraphicsResetStatus == 0) {
                return null;
            }
            if (!resetStatusLogged) {
                resetStatusLogged = true;
                int strategy = org.lwjgl.opengl.GL11C.glGetInteger(org.lwjgl.opengl.GL45C.GL_RESET_NOTIFICATION_STRATEGY);
                Log.info("Stall watch: GPU reset notification " + (strategy == org.lwjgl.opengl.GL45C.GL_LOSE_CONTEXT_ON_RESET
                        ? "on (the driver reports resets)" : "off (not a robust context: driver stalls are what shows a GPU hang)"));
            }
            int st = org.lwjgl.opengl.GL45C.glGetGraphicsResetStatus();
            return st == 0 ? null : st == org.lwjgl.opengl.GL45C.GL_GUILTY_CONTEXT_RESET ? "guilty" : st == org.lwjgl.opengl.GL45C.GL_INNOCENT_CONTEXT_RESET ? "innocent" : "unknown cause";
        } catch (Throwable t) {
            return null;
        }
    }

    /** Render thread, after the swap. */
    public static void frameEnd() {
        frames++;
    }

    private static synchronized void start() {
        if (watcher != null) {
            return;
        }
        Thread t = new Thread(StallWatch::loop, "Antimatter stall watch");
        t.setDaemon(true);
        t.setPriority(Thread.MAX_PRIORITY); // a stalled render thread must not also starve its witness
        watcher = t;
        t.start();
        gcListener();
    }

    private static void loop() {
        long last = frames;
        long since = System.nanoTime();
        long callSince = 0;
        long callCpu = -1;
        boolean rejectLogged = false;
        long nextStack = FIRST_STACK_NS;
        boolean dumped = false;
        boolean dumped2 = false;
        boolean driverSeen = false;
        String driverPrev = null;
        String lastStack = null;
        long jvmLogged = 0;
        while (Feature.FORENSICS.on()) {
            long t0 = System.nanoTime();
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                return;
            }
            long now = System.nanoTime();
            try {
                long late = now - t0 - SEC;
                if (late > 3 * SEC / 2) {
                    // this thread could not run either: a GC or safepoint pause stopped every Java thread
                    if (now - jvmLogged > 10 * SEC) {
                        jvmLogged = now;
                        Log.warn(String.format(Locale.ROOT, "Stall watch: the whole JVM stood still for %.1f s (every Java thread, not only the render thread: GC or a safepoint)", late / 1e9));
                    }
                    since = now; // the render thread could not run in that time either
                    continue;
                }
                long f = frames;
                Thread rt0 = renderThread;
                long cpu = cpuTime(rt0);
                if (f != last) {
                    long stood = now - since;
                    if (stood >= FIRST_STACK_NS && lastStack != null) {
                        Log.warn(String.format(Locale.ROOT, "Stall watch: frames again, the render thread stood about %.0f s", stood / 1e9));
                    }
                    last = f;
                    since = now;
                    nextStack = FIRST_STACK_NS;
                    dumped = dumped2 = driverSeen = rejectLogged = false;
                    driverPrev = null;
                    lastStack = null;
                    continue;
                }
                Thread rt = renderThread;
                if (!watched || rt == null || !rt.isAlive()) {
                    since = now; // loading: long frames there are loads, not stalls; ended: the game is closing
                    continue;
                }
                long age = now - since;
                if (age < SEC) {
                    continue;
                }
                StackTraceElement[] st = rt.getStackTrace();
                String call = driverCall(st);
                // a driver stall: the same GL or GLFW call, same stack, on two samples a second apart (one sample could
                // catch a quick call inside a long frame of Java work)
                String here = call == null ? null : format(st);
                if (here != null && !here.equals(driverPrev)) {
                    callSince = now; // the CPU window starts where this driver call was first seen: frame work before it does not count
                    callCpu = cpu;
                }
                if (!driverSeen && age >= DRIVER_STALL_NS && here != null && here.equals(driverPrev)) {
                    long used = cpu >= 0 && callCpu >= 0 ? cpu - callCpu : -1;
                    String no = StallVerdict.notGpu(age, now - callSince, used, call, windowActive(), false, now < quietUntil,
                            CompileWindow.since(since - SEC), GpuReset.software());
                    if (no == null) {
                        driverSeen = true;
                        driverStallCall = call;
                        driverStallStack = here;
                        driverStallCpu = used;
                        driverStallWindow = now - callSince;
                        driverStallNs = age;
                    } else if (!rejectLogged) {
                        rejectLogged = true;
                        Log.info(String.format(Locale.ROOT, "Stall watch: %.0f s inside the graphics driver (%s), not counted as a GPU stall: %s",
                                age / 1e9, call, no));
                    }
                }
                driverPrev = here;
                if (age < FIRST_STACK_NS) {
                    continue;
                }
                if (age >= nextStack) {
                    // 3 s, 5 s, then every 5 s up to 30 s, then once a minute (a hard freeze must not flood the log)
                    nextStack += nextStack == FIRST_STACK_NS ? DUMP_NS - FIRST_STACK_NS : nextStack >= SECOND_DUMP_NS ? LATE_REPEAT_NS : REPEAT_NS;
                    if (lastStack == null) {
                        stalls++;
                    }
                    String s = format(st);
                    boolean full = !dumped && age >= DUMP_NS || !dumped2 && age >= SECOND_DUMP_NS;
                    if (full) {
                        if (age >= SECOND_DUMP_NS) {
                            dumped2 = true;
                        }
                        dumped = true;
                        Log.warn(String.format(Locale.ROOT, "Stall watch: no frame for %.0f s%s. Threads:%n%s", age / 1e9,
                                call != null ? ", the render thread is inside the graphics driver (" + call + ")" : "", dump(rt)));
                    } else if (s.equals(lastStack)) {
                        Log.warn(String.format(Locale.ROOT, "Stall watch: no frame for %.0f s, render thread %s, same stack as before",
                                age / 1e9, rt.getState()));
                    } else {
                        Log.warn(String.format(Locale.ROOT, "Stall watch: no frame for %.0f s, render thread %s%s:%n%s", age / 1e9, rt.getState(),
                                call != null ? " inside the graphics driver (" + call + ")" : "", s));
                    }
                    lastStack = s;
                }
            } catch (Throwable t) {
                Guard.fail(Feature.FORENSICS, t);
                return;
            }
        }
    }

    // ---------------------------------------------------------------- driver stalls

    /**
     * The graphics or window call the render thread is in, by the class it belongs to (VK12, GL11C, SDLEvents), else null.
     * LWJGL's own JNI class only carries the call; on newer Java it goes through Java's foreign functions and is no native method there.
     */
    static String driverCall(StackTraceElement[] st) {
        if (st.length == 0 || !st[0].getClassName().startsWith("org.lwjgl.") || !st[0].isNativeMethod() && !st[0].getClassName().equals("org.lwjgl.system.JNI")) {
            return null;
        }
        for (StackTraceElement e : st) {
            String c = e.getClassName();
            if (!c.startsWith("org.lwjgl.")) {
                break;
            }
            if (!c.startsWith("org.lwjgl.system.")) {
                return c.substring(c.lastIndexOf('.') + 1) + "." + e.getMethodName();
            }
        }
        return st[0].getClassName() + "." + st[0].getMethodName();
    }

    /** A thread's CPU time in ns, or -1 when the JVM cannot tell. One clock read: cheap enough for once a second. */
    private static long cpuTime(Thread t) {
        try {
            ThreadMXBean mx = ManagementFactory.getThreadMXBean();
            return t == null || !mx.isThreadCpuTimeSupported() ? -1 : mx.getThreadCpuTime(t.threadId());
        } catch (Throwable e) {
            return -1;
        }
    }

    private static boolean windowActive() {
        try {
            return net.minecraft.client.Minecraft.getInstance().isWindowActive();
        } catch (Throwable t) {
            return false;
        }
    }

    // ---------------------------------------------------------------- dumps

    private static String format(StackTraceElement[] st) {
        StringBuilder b = new StringBuilder();
        for (StackTraceElement e : st) {
            b.append("\tat ").append(e).append('\n');
        }
        return b.toString();
    }

    /** The render thread, every Antimatter thread, the server thread, lock owners they wait for, and deadlocks. */
    static String dump(Thread render) {
        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        boolean monitors = mx.isObjectMonitorUsageSupported();
        boolean syncs = mx.isSynchronizerUsageSupported();
        Map<Long, Thread> pick = new LinkedHashMap<>();
        pick.put(render.threadId(), render);
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            String n = t.getName();
            if (t != Thread.currentThread() && (n.regionMatches(true, 0, "antimatter", 0, 10) || n.equals("Server thread"))) {
                pick.putIfAbsent(t.threadId(), t);
            }
        }
        long[] ids = pick.keySet().stream().mapToLong(Long::longValue).toArray();
        ThreadInfo[] infos = mx.getThreadInfo(ids, monitors, syncs);
        StringBuilder b = new StringBuilder();
        java.util.Set<Long> shown = new java.util.HashSet<>();
        for (ThreadInfo ti : infos) {
            if (ti != null) {
                append(b, ti);
                shown.add(ti.getThreadId());
            }
        }
        // whoever owns a lock one of them waits for (a vanilla worker, a mod thread), once
        for (ThreadInfo ti : infos) {
            if (ti != null && ti.getLockOwnerId() >= 0 && shown.add(ti.getLockOwnerId())) {
                ThreadInfo o = mx.getThreadInfo(new long[]{ti.getLockOwnerId()}, monitors, syncs)[0];
                if (o != null) {
                    b.append("(owner of a lock ").append(ti.getThreadName()).append(" waits for)\n");
                    append(b, o);
                }
            }
        }
        long[] dead = syncs ? mx.findDeadlockedThreads() : mx.findMonitorDeadlockedThreads();
        if (dead != null) {
            b.append("DEADLOCK between threads ").append(Arrays.toString(dead)).append(":\n");
            for (ThreadInfo ti : mx.getThreadInfo(dead, monitors, syncs)) {
                if (ti != null && shown.add(ti.getThreadId())) {
                    append(b, ti);
                }
            }
        } else {
            b.append("No deadlock between Java locks.\n");
        }
        return b.toString();
    }

    /** ThreadInfo.toString cuts stacks at 8 frames; this prints them whole, with held locks under their frames. */
    private static void append(StringBuilder b, ThreadInfo ti) {
        b.append('"').append(ti.getThreadName()).append("\" #").append(ti.getThreadId()).append(' ').append(ti.getThreadState());
        if (ti.getLockName() != null) {
            b.append(" on ").append(ti.getLockName());
        }
        if (ti.getLockOwnerName() != null) {
            b.append(" owned by \"").append(ti.getLockOwnerName()).append("\" #").append(ti.getLockOwnerId());
        }
        if (ti.isInNative()) {
            b.append(" (in native)");
        }
        b.append('\n');
        StackTraceElement[] st = ti.getStackTrace();
        MonitorInfo[] mons = ti.getLockedMonitors();
        for (int i = 0; i < st.length; i++) {
            b.append("\tat ").append(st[i]).append('\n');
            for (MonitorInfo m : mons) {
                if (m.getLockedStackDepth() == i) {
                    b.append("\t- locked ").append(m).append('\n');
                }
            }
        }
        LockInfo[] held = ti.getLockedSynchronizers();
        if (held.length > 0) {
            b.append("\tLocked synchronizers: ").append(Arrays.toString(held)).append('\n');
        }
        b.append('\n');
    }

    // ---------------------------------------------------------------- GC pauses

    private static void gcListener() {
        try {
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                String name = gc.getName();
                // pause collectors only: G1 Young/Old, Parallel, Serial, "ZGC ... Pauses", "Shenandoah Pauses" (cycles
                // and G1's concurrent cycle run beside the game and are no pause)
                boolean pauses = name.contains("Pauses") || !(name.contains("Concurrent") || name.contains("Cycles"));
                if (pauses && gc instanceof NotificationEmitter em) {
                    em.addNotificationListener((n, h) -> {
                        if (GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(n.getType())) {
                            onGc(GarbageCollectionNotificationInfo.from((CompositeData) n.getUserData()));
                        }
                    }, null, null);
                }
            }
        } catch (Throwable t) {
            Log.warn("Stall watch: GC pauses not watched: " + t);
        }
    }

    private static final ee.vance.antimatter.memory.MemoryFull FULL = new ee.vance.antimatter.memory.MemoryFull();

    private static void onGc(GarbageCollectionNotificationInfo info) {
        try {
            var gi = info.getGcInfo();
            if (FULL.pause(System.nanoTime(), gi.getDuration(), heap(gi.getMemoryUsageAfterGc()), Runtime.getRuntime().maxMemory())) ee.vance.antimatter.client.MemoryNotice.full();
            if (gi.getDuration() < GC_LOG_MS) {
                return;
            }
            gcPausesLogged++;
            Log.warn(String.format(Locale.ROOT, "GC pause %d ms (%s, %s, %s): heap %d MB before, %d MB after, %d MB max",
                    gi.getDuration(), info.getGcName(), info.getGcAction(), info.getGcCause(), heap(gi.getMemoryUsageBeforeGc()) >> 20,
                    heap(gi.getMemoryUsageAfterGc()) >> 20, Runtime.getRuntime().maxMemory() >> 20));
        } catch (Throwable t) {
            Log.warn("Stall watch: GC pause not readable: " + t);
        }
    }

    private static long heap(Map<String, MemoryUsage> pools) {
        long used = 0;
        for (Map.Entry<String, MemoryUsage> e : pools.entrySet()) {
            String k = e.getKey();
            if (!k.contains("Metaspace") && !k.contains("Class") && !k.contains("Code")) {
                used += e.getValue().getUsed();
            }
        }
        return used;
    }

    /** One line for /antimatter stalls. */
    public static String line() {
        return "Stall watch: " + (watcher != null ? "on" : Feature.FORENSICS.on() ? "starts with the first frame" : "off") + ", " + stalls
                + " render thread stalls of 3 s or more, " + gcPausesLogged + " GC pauses over 500 ms, " + GpuReset.events() + " GPU stalls or resets";
    }
}
