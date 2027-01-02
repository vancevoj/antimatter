package rip.antimatter.probe;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;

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

/** Guard an ordinary client quit after disconnection. Never interrupt a running save. */
public final class ExitWatch {
    static final long WAIT_MS = 10_000;
    private static volatile long closingAt;
    private static volatile boolean normalExit;
    public static void plainQuit() { normalExit = true; }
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
            Guard.fail(Feature.FORENSICS, "quit", t);
        }
    }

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
                if (now - close < 1_000_000_000L) continue;
                Report r = report(render, (now - t0) / 1_000_000_000L);
                if (r.exiting() && normalExit && r.fromQuit() && exitSeen == 0) {
                    exitSeen = now;
                }
                boolean due = exitSeen != 0 ? now - exitSeen >= EXIT_GRACE_MS * 1_000_000L
                        : !r.exiting() && closeExpired(close, now);
                if (!due) {
                    continue;
                }
                if (!serverStopped()) continue;
                String line = "Quit guard: ended the game " + String.format("%.1f", (now - t0) / 1e9)
                        + " s after Quit (" + (serverStopped() ? "world saved, integrated server stopped" : "the integrated server could not stop") + "); cut " + r.blockers();
                try {
                    Path dir = rip.antimatter.core.Config.directory().getParent().resolve("logs");
                    Files.createDirectories(dir);
                    Files.write(dir.resolve(FILE), (r.text() + line + "\n").getBytes(StandardCharsets.UTF_8));
                } catch (Throwable ignored) {
                    // the halt matters more than the report
                }
                say(line);
                Runtime.getRuntime().halt(0);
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
            Path dir = rip.antimatter.core.Config.directory().getParent().resolve("logs");
            Files.createDirectories(dir);
            Files.write(dir.resolve(FILE), r.text().getBytes(StandardCharsets.UTF_8));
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
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
        net.minecraft.server.integrated.IntegratedServer s = mc == null ? null : mc.getIntegratedServer();
        if (s != null && !s.isServerStopped()) {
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
    static final class Report {
        private final String summary;
        private final String text;
        private final boolean exiting;
        private final boolean fromQuit;
        private final String blockers;

        public Report(String summary, String text, boolean exiting, boolean fromQuit, String blockers) {
            this.summary = summary;
            this.text = text;
            this.exiting = exiting;
            this.fromQuit = fromQuit;
            this.blockers = blockers;
        }

        public String summary() { return summary; }
        public String text() { return text; }
        public boolean exiting() { return exiting; }
        public boolean fromQuit() { return fromQuit; }
        public String blockers() { return blockers; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Report)) return false;
            Report that = (Report) value;
            return java.util.Objects.equals(this.summary, that.summary)
                    && java.util.Objects.equals(this.text, that.text)
                    && this.exiting == that.exiting
                    && this.fromQuit == that.fromQuit
                    && java.util.Objects.equals(this.blockers, that.blockers);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.summary, this.text, this.exiting, this.fromQuit, this.blockers);
        }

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
        boolean fromQuit = normalExit;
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
        sb.append('"').append(ti.getThreadName()).append("\" #").append(ti.getThreadId())
                .append(' ').append(ti.getThreadState());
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
