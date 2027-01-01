package ee.vance.antimatter.probe;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.lang.management.LockInfo;
import java.lang.management.ManagementFactory;
import java.lang.management.MonitorInfo;
import java.lang.management.ThreadInfo;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A quit that never ends ({@code probe.forensics}, {@code quit.guard}). When the client begins to quit, one daemon thread
 * sleeps {@link #WAIT_MS}; on a normal quit the process is gone long before it wakes. If it wakes, the game is still
 * running: it writes every thread with its state, the lock it waits on and who holds that lock, and its full stack to
 * {@code logs/antimatter-quit-stuck.txt}, and one line naming the blocker: the shutdown hook the exiting thread still
 * waits for (and the mod in its stack, and the thread holding what that hook waits on), or the render thread when the JVM
 * never began to exit.
 *
 * <p>Quit guard (Vance: Quit just closes the game): once the integrated server has fully stopped (the world save is done)
 * the game is ended (see quick exit below) when other mods' shutdown hooks still run {@link #EXIT_GRACE_MS} after a
 * plain Quit (System.exit from {@code Minecraft.destroy}, not a crash) began the exit, or when the client still sits in
 * {@code Minecraft.close} {@link #DESTROY_GRACE_MS} after disconnect without starting the exit. The stuck report is written
 * first, with one line naming what was cut. A normal quit ends on its own well before either.
 *
 * <p>Quick exit: the JVM's own way out ({@code Runtime.exit} and {@code Runtime.halt} alike) ends in libc
 * {@code exit()}, which runs every native library's exit handlers and destructors; one of them (a GL driver with a second
 * context alive, an audio backend) can hang there forever, where no Java thread runs any more. So on a plain Quit one
 * more shutdown hook waits for the other hooks (at most {@link #HOOK_GRACE_MS}) and for the integrated server to stop,
 * deletes the files queued with deleteOnExit, flushes stdout, stderr and the log (each bounded), and ends the process
 * with libc {@code _exit(0)} (through JNA, which Minecraft ships): no native exit handler runs. Status 0, as Quit asks.
 * On Windows {@code _exit} still lets every loaded library say goodbye (a driver can hang there), so it is
 * {@code TerminateProcess} on ourselves.
 * Fallback without JNA: {@code Runtime.halt(0)}.
 */
public final class ExitWatch {
    static final long WAIT_MS = 10_000;
    private static volatile long closingAt;
    static final String FILE = "antimatter-quit-stuck.txt";
    private static Thread watcher;

    private ExitWatch() {
    }

    /** An absent hook leaves the timeout disarmed. The client may still be saving mod data. */
    public static void clientClosing() {
        closingAt = System.nanoTime();
    }

    /** From the render thread as the client begins to quit (Minecraft.destroy). */
    public static synchronized void start() {
        if (watcher != null || !(Feature.FORENSICS.on() || Feature.QUIT_GUARD.on())) {
            return;
        }
        try {
            long t0 = System.nanoTime();
            Thread render = Thread.currentThread();
            Thread t = new Thread(() -> watch(render, t0), "Antimatter quit watch");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            watcher = t;
            t.start();
        } catch (Throwable t) {
            Guard.fail(Feature.FORENSICS, t);
        }
        if (Feature.QUIT_GUARD.on()) {
            try {
                Thread render = Thread.currentThread();
                java.util.Set<Thread> before = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                before.addAll(Thread.getAllStackTraces().keySet());
                List<Thread> hooks = registeredHooks();
                prepareExit();
                Runtime.getRuntime().addShutdownHook(new Thread(() -> quickExit(render, before, hooks), "Antimatter quick exit"));
            } catch (Throwable t) {
                Guard.fail(Feature.QUIT_GUARD, t);
            }
        }
    }

    /** How long other shutdown hooks get before the quick exit (CraftPresence's took 80 to 210 ms on Vance's machine). */
    static final long HOOK_GRACE_MS = 1_500;
    private static volatile Object nativeExit;
    private static volatile Object[] nativeExitWith;

    /** Resolves the call that ends the process while the game still runs normally, so the exit path only makes it. */
    private static void prepareExit() {
        try {
            boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows");
            // -1 is what GetCurrentProcess returns: this process
            nativeExitWith = windows ? new Object[]{com.sun.jna.Pointer.createConstant(-1L), 0} : new Object[]{0};
            nativeExit = com.sun.jna.NativeLibrary.getInstance(windows ? "kernel32" : "c").getFunction(windows ? "TerminateProcess" : "_exit");
        } catch (Throwable ignored) {
            nativeExit = null; // Runtime.halt then
        }
    }

    /**
     * The quick exit hook: only for an exit that Minecraft.destroy started (a plain Quit, status 0). Waits for the hooks
     * that were not there before Quit (at most HOOK_GRACE_MS) and for the world save, then ends the process without the
     * native exit handlers.
     */
    private static void quickExit(Thread render, java.util.Set<Thread> before, List<Thread> hooks) {
        try {
            if (closingAt == 0 || !exitFromDestroy(render.getStackTrace())) {
                return; // a crash or another exit: the JVM's own way out
            }
            long end = System.nanoTime() + HOOK_GRACE_MS * 1_000_000L;
            // the hooks registered before Quit, and any non-daemon thread started since (a hook added during close)
            List<Thread> late = new ArrayList<>(hooks);
            for (Thread t : Thread.getAllStackTraces().keySet()) {
                if (t != Thread.currentThread() && !before.contains(t) && !t.isDaemon() && !late.contains(t)) {
                    late.add(t);
                }
            }
            for (Thread t : late) {
                long left = (end - System.nanoTime()) / 1_000_000L;
                if (left > 0) {
                    t.join(left);
                }
            }
            String serverCut = waitForServer();
            List<String> cut = new ArrayList<>();
            if (serverCut != null) {
                cut.add(serverCut);
            }
            for (Thread t : late) {
                if (t.isAlive()) {
                    cut.add("\"" + t.getName() + "\"");
                }
            }
            if (!cut.isEmpty()) {
                bounded(() -> {
                    Report r = report(render, (HOOK_GRACE_MS + 999) / 1000);
                    String line = "Quit guard: ended the game " + HOOK_GRACE_MS / 1000.0 + " s into its exit ("
                            + (serverCut == null ? "world saved" : "the integrated server could not stop") + "); cut " + cut + "; " + r.blockers();
                    Path dir = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("logs");
                    Files.createDirectories(dir);
                    Files.writeString(dir.resolve(FILE), r.text() + line + "\n", StandardCharsets.UTF_8);
                    say(line);
                }, 500);
            }
            end();
        } catch (Throwable ignored) {
            // the JVM's own way out
        }
    }

    /** How long the quick exit waits for an integrated server that can no longer finish (see {@link #waitForServer}). */
    static final long SERVER_STUCK_MS = 5_000;
    /** The longest wait for the integrated server in any case: a save that takes longer is stuck. */
    static final long SERVER_MAX_MS = 60_000;

    /**
     * Waits for the integrated server to stop, so the world save finishes first. A quit while a world still loads leaves
     * the server waiting for chunk work that the game's worker threads, already shut down by Minecraft.close, will never
     * do: it would wait forever, and with it this hook and the whole exit. Vanilla's exit does not wait for the server
     * thread at all. So the wait ends {@link #SERVER_STUCK_MS} after those workers are gone, and after
     * {@link #SERVER_MAX_MS} in any case. Returns null when the server stopped, else what was cut.
     */
    static String waitForServer() throws InterruptedException {
        long start = System.nanoTime();
        long workersGoneAt = 0;
        while (!serverStopped()) {
            long now = System.nanoTime();
            if (workersGoneAt == 0 && workersShutDown()) {
                workersGoneAt = now;
            }
            if (serverWaitOver(start, workersGoneAt, now)) {
                return "\"Server thread\" (" + (workersGoneAt != 0 ? "still waiting for chunk work after the worker threads stopped"
                        : "not stopped " + SERVER_MAX_MS / 1000 + " s into the exit") + ")";
            }
            Thread.sleep(50); // the world save always finishes first
        }
        return null;
    }

    static boolean serverWaitOver(long start, long workersGoneAt, long now) {
        return now - start >= SERVER_MAX_MS * 1_000_000L || (workersGoneAt != 0 && now - workersGoneAt >= SERVER_STUCK_MS * 1_000_000L);
    }

    private static boolean workersShutDown() {
        try {
            return net.minecraft.Util.backgroundExecutor().isShutdown();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Runs {@code r} on a daemon helper and waits at most {@code ms}. */
    private static void bounded(ThrowingRunnable r, long ms) {
        Thread t = new Thread(() -> {
            try {
                r.run();
            } catch (Throwable ignored) {
                // best effort
            }
        }, "Antimatter exit helper");
        t.setDaemon(true);
        t.start();
        try {
            t.join(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    interface ThrowingRunnable {
        void run() throws Exception;
    }

    /**
     * Ends the process with status 0 without libc exit(): files queued with deleteOnExit are deleted (the JVM's own hook
     * for them would not run), stdout, stderr and the log are flushed, each bounded, then _exit(0) (halt without JNA).
     */
    static void end() {
        bounded(ExitWatch::deleteOnExitFiles, 300);
        bounded(() -> {
            System.out.flush();
            System.err.flush();
        }, 300);
        bounded(ExitWatch::flushLog, 300);
        Object f = nativeExit;
        if (f != null) {
            try {
                ((com.sun.jna.Function) f).invoke(nativeExitWith);
            } catch (Throwable ignored) {
                // halt below
            }
        }
        Runtime.getRuntime().halt(0);
    }

    /** Every log4j file and console appender writes out what it buffered. */
    private static void flushLog() {
        Object ctx = org.apache.logging.log4j.LogManager.getContext(false);
        if (ctx instanceof org.apache.logging.log4j.core.LoggerContext lc) {
            for (org.apache.logging.log4j.core.Appender a : lc.getConfiguration().getAppenders().values()) {
                if (a instanceof org.apache.logging.log4j.core.appender.AbstractOutputStreamAppender<?> o) {
                    o.getManager().flush();
                }
            }
        }
    }

    /** The shutdown hooks registered so far (java.lang.ApplicationShutdownHooks, read through Unsafe), else none. */
    @SuppressWarnings({"unchecked", "removal"})
    private static List<Thread> registeredHooks() {
        try {
            Object map = staticField("java.lang.ApplicationShutdownHooks", "hooks");
            if (map instanceof Map<?, ?> m) {
                synchronized (Class.forName("java.lang.ApplicationShutdownHooks")) {
                    return new ArrayList<>((java.util.Collection<Thread>) m.keySet());
                }
            }
        } catch (Throwable ignored) {
            // the new-thread rule alone
        }
        return new ArrayList<>();
    }

    @SuppressWarnings("removal")
    private static Object staticField(String cls, String name) throws Exception {
        java.lang.reflect.Field uf = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        uf.setAccessible(true);
        sun.misc.Unsafe u = (sun.misc.Unsafe) uf.get(null);
        java.lang.reflect.Field f = Class.forName(cls).getDeclaredField(name);
        return u.getObject(u.staticFieldBase(f), u.staticFieldOffset(f));
    }

    /** java.io.DeleteOnExitHook's files (read through Unsafe: java.io is not open to mods), deleted newest first. */
    @SuppressWarnings("unchecked")
    private static void deleteOnExitFiles() throws Exception {
        Object set = staticField("java.io.DeleteOnExitHook", "files");
        if (set == null) {
            return;
        }
        List<String> files = new ArrayList<>((java.util.Collection<String>) set);
        java.util.Collections.reverse(files);
        for (String name : files) {
            new java.io.File(name).delete();
        }
    }

    /** How long other mods' shutdown hooks get once a plain Quit has started the JVM's exit (Vance: Quit just closes). */
    static final long EXIT_GRACE_MS = 2_000;
    /** Grace time for Minecraft.close, starting after disconnect. */
    static final long DESTROY_GRACE_MS = 5_000;

    static boolean closeExpired(long start, long now) {
        return start != 0 && now - start >= DESTROY_GRACE_MS * 1_000_000L;
    }

    private static void watch(Thread render, long t0) {
        if (!Feature.QUIT_GUARD.on()) {
            reportOnly(render, t0);
            return;
        }
        long exitSeen = 0;
        long dueAt = 0;
        long workersGoneAt = 0;
        boolean reported = false;
        try {
            while (true) {
                Thread.sleep(250);
                long now = System.nanoTime();
                if (now - t0 > 120_000_000_000L) {
                    return;
                }
                long close = closingAt;
                if (close == 0) {
                    if (!reported && now - t0 >= WAIT_MS * 1_000_000L) {
                        reportOnly(render, t0);
                        reported = true;
                    }
                    continue;
                }
                Report r = report(render, (now - t0) / 1_000_000_000L);
                if (r.exiting() && r.fromQuit() && exitSeen == 0) {
                    exitSeen = now;
                }
                boolean due = exitSeen != 0 ? now - exitSeen >= EXIT_GRACE_MS * 1_000_000L
                        : !r.exiting() && closeExpired(close, now);
                if (!due) {
                    continue;
                }
                if (!serverStopped()) {
                    // the same bound as the quick exit: a server that can no longer stop does not keep the game open
                    if (dueAt == 0) dueAt = now;
                    if (workersGoneAt == 0 && workersShutDown()) workersGoneAt = now;
                    if (!serverWaitOver(dueAt, workersGoneAt, now)) continue;
                }
                String line = "Quit guard: ended the game " + String.format("%.1f", (now - t0) / 1e9)
                        + " s after Quit (" + (serverStopped() ? "world saved, integrated server stopped" : "the integrated server could not stop") + "); cut " + r.blockers();
                try {
                    Path dir = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("logs");
                    Files.createDirectories(dir);
                    Files.writeString(dir.resolve(FILE), r.text() + line + "\n", StandardCharsets.UTF_8);
                } catch (Throwable ignored) {
                    // the halt matters more than the report
                }
                say(line);
                end();
            }
        } catch (Throwable ignored) {
            // no halt
        }
    }

    /** Guard off: only the stuck report after WAIT_MS. */
    private static void reportOnly(Thread render, long t0) {
        try {
            sleepUntil(t0 + WAIT_MS * 1_000_000L);
            Report r = report(render, WAIT_MS / 1000);
            Path dir = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve("logs");
            Files.createDirectories(dir);
            Files.writeString(dir.resolve(FILE), r.text(), StandardCharsets.UTF_8);
            say(r.summary() + " (every thread: logs/" + FILE + ")");
        } catch (Throwable ignored) {
            // no report
        }
    }

    private static void sleepUntil(long nanos) throws InterruptedException {
        for (long left; (left = nanos - System.nanoTime()) > 0; ) {
            Thread.sleep(Math.max(1, left / 1_000_000L));
        }
    }

    /** The log, and stderr too: the launcher keeps stderr, and another hook may already have closed the log. */
    private static void say(String line) {
        System.err.println("[Antimatter] " + line);
        System.err.flush();
        Log.warn(line);
    }

    /** No integrated server, or its thread has ended: the world is saved. */
    static boolean serverStopped() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        net.minecraft.client.server.IntegratedServer s = mc == null ? null : mc.getSingleplayerServer();
        if (s != null && !s.isShutdown()) {
            return false;
        }
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            if (t.isAlive() && t.getName().equals("Server thread")) {
                return false;
            }
        }
        return true;
    }

    /**
     * {@code exiting}: System.exit has begun; {@code fromQuit}: it was called by Minecraft.destroy (status 0, a plain
     * Quit); {@code blockers}: the hook still joined and what it waits behind.
     */
    record Report(String summary, String text, boolean exiting, boolean fromQuit, String blockers) {
    }

    static Report report(Thread render, long seconds) {
        boolean exiting = exiting();
        ThreadInfo[] infos = ManagementFactory.getThreadMXBean().dumpAllThreads(true, true);
        Map<Long, ThreadInfo> byId = new HashMap<>();
        for (ThreadInfo ti : infos) {
            byId.put(ti.getThreadId(), ti);
        }
        Map<Integer, Thread> byIdentity = new HashMap<>();
        for (Thread t : Thread.getAllStackTraces().keySet()) {
            byIdentity.put(System.identityHashCode(t), t);
        }
        // The exiting thread runs the hooks and joins them one by one: the Thread it waits on is the hook still running.
        List<String> blockers = new ArrayList<>();
        boolean fromQuit = false;
        for (ThreadInfo ti : infos) {
            if (runsHooks(ti)) {
                fromQuit |= exitFromDestroy(ti.getStackTrace());
            }
            if (runsHooks(ti) && ti.getLockInfo() != null) {
                Thread hook = byIdentity.get(ti.getLockInfo().getIdentityHashCode());
                if (hook != null && hook != Thread.currentThread()) {
                    blockers.add("shutdown hook " + chain(byId.get(hook.getId()), byId));
                }
            }
        }
        String named = blockers.isEmpty() ? "a hook this dump cannot name" : String.join("; ", blockers);
        String summary;
        if (exiting) {
            summary = "Quit: the game is still running " + seconds + " s after Quit, in the JVM's shutdown hooks; waiting for " + named;
        } else {
            summary = "Quit: the game is still running " + seconds + " s after Quit and has not begun to exit; render thread: "
                    + chain(byId.get(render.getId()), byId);
        }
        StringBuilder sb = new StringBuilder();
        sb.append(summary).append("\n\n");
        sb.append(java.time.LocalDateTime.now().withNano(0)).append(", java ").append(System.getProperty("java.vm.version")).append(", ")
                .append(infos.length).append(" threads\n\n");
        for (ThreadInfo ti : infos) {
            dump(sb, ti);
        }
        return new Report(summary, sb.toString(), exiting, fromQuit, named);
    }

    /** True once System.exit has begun (hooks can no longer be added). */
    static boolean exiting() {
        Thread probe = new Thread(() -> {
        }, "Antimatter exit probe");
        try {
            Runtime.getRuntime().addShutdownHook(probe);
        } catch (IllegalStateException e) {
            return true;
        }
        try {
            Runtime.getRuntime().removeShutdownHook(probe);
        } catch (IllegalStateException ignored) {
            // began to exit in between: the empty probe runs as a hook, harmlessly
        }
        return false;
    }

    /** System.exit called straight from Minecraft.destroy, which only ever exits with 0. */
    static boolean exitFromDestroy(StackTraceElement[] st) {
        for (int i = 0; i + 1 < st.length; i++) {
            if (st[i].getClassName().equals("java.lang.System") && st[i].getMethodName().equals("exit")) {
                return st[i + 1].getClassName().equals("net.minecraft.client.Minecraft") && st[i + 1].getMethodName().equals("destroy");
            }
        }
        return false;
    }

    private static boolean runsHooks(ThreadInfo ti) {
        for (StackTraceElement e : ti.getStackTrace()) {
            if (e.getClassName().equals("java.lang.ApplicationShutdownHooks") && e.getMethodName().equals("runHooks")) {
                return true;
            }
        }
        return false;
    }

    /** "name" [mod] STATE at frame, then up to two lock owners it waits behind. */
    static String chain(ThreadInfo ti, Map<Long, ThreadInfo> byId) {
        if (ti == null) {
            return "(gone)";
        }
        StringBuilder sb = new StringBuilder(one(ti));
        ThreadInfo cur = ti;
        for (int i = 0; i < 2 && cur.getLockOwnerId() >= 0; i++) {
            ThreadInfo owner = byId.get(cur.getLockOwnerId());
            if (owner == null) {
                break;
            }
            sb.append(", behind a lock held by ").append(one(owner));
            cur = owner;
        }
        return sb.toString();
    }

    private static String one(ThreadInfo ti) {
        StackTraceElement[] st = ti.getStackTrace();
        String mod = Forensics.owner(st);
        return "\"" + ti.getThreadName() + "\"" + (mod != null ? " [" + mod + "]" : "") + " " + ti.getThreadState() + " at " + where(st);
    }

    /** The first frame outside the JDK (what the thread was doing), else the top frame. */
    private static String where(StackTraceElement[] st) {
        for (StackTraceElement e : st) {
            String c = e.getClassName();
            if (!c.startsWith("java.") && !c.startsWith("jdk.") && !c.startsWith("sun.")) {
                return e.getClassName() + "." + e.getMethodName() + (e.getLineNumber() > 0 ? ":" + e.getLineNumber() : "");
            }
        }
        return st.length > 0 ? st[0].getClassName() + "." + st[0].getMethodName() : "(no stack)";
    }

    private static void dump(StringBuilder sb, ThreadInfo ti) {
        StackTraceElement[] st = ti.getStackTrace();
        String mod = Forensics.owner(st);
        sb.append('"').append(ti.getThreadName()).append("\" #").append(ti.getThreadId()).append(ti.isDaemon() ? " daemon" : "")
                .append(" prio=").append(ti.getPriority()).append(' ').append(ti.getThreadState());
        if (mod != null) {
            sb.append(" [").append(mod).append(']');
        }
        sb.append('\n');
        LockInfo lock = ti.getLockInfo();
        if (lock != null) {
            sb.append("   waiting on ").append(lock);
            if (ti.getLockOwnerName() != null) {
                sb.append(" held by \"").append(ti.getLockOwnerName()).append("\" #").append(ti.getLockOwnerId());
            }
            sb.append('\n');
        }
        MonitorInfo[] monitors = ti.getLockedMonitors();
        for (int i = 0; i < st.length; i++) {
            sb.append("      at ").append(st[i]).append('\n');
            for (MonitorInfo m : monitors) {
                if (m.getLockedStackDepth() == i) {
                    sb.append("      - locked ").append(m).append('\n');
                }
            }
        }
        LockInfo[] syncs = ti.getLockedSynchronizers();
        if (syncs.length > 0) {
            sb.append("   holds");
            for (LockInfo l : syncs) {
                sb.append(' ').append(l);
            }
            sb.append('\n');
        }
        sb.append('\n');
    }
}
