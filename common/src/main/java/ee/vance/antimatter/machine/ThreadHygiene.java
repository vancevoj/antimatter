package ee.vance.antimatter.machine;

import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.Stream;

/**
 * Background workers yield to the render thread. Vanilla raises the render thread's Java priority, which Linux
 * ignores, and runs chunk meshing, world generation, lighting and IO on as many workers as there are cores at the
 * same OS priority as the render thread. When the CPU is busy the render thread then waits its turn behind them.
 *
 * <ul>
 *   <li>Linux: each known background worker gets {@code nice +N} through {@code setpriority(PRIO_PROCESS, tid)}
 *       (JNA, which Minecraft ships). Lowering one's own priority needs no root.</li>
 *   <li>Windows: Java priorities map to OS priorities there, so workers get BELOW_NORMAL. On macOS the JVM leaves them
 *       without effect.</li>
 * </ul>
 * A slow sweep (every 2 s, on its own low priority daemon thread) catches pools that grow or replace threads.
 * Reversible: {@link #revert()} restores what it changed where the OS allows (Linux needs RLIMIT_NICE for that;
 * otherwise the next launch with the feature off is clean). The render, server, sound and network threads are never
 * touched: simulation and audio keep their priority.
 */
public final class ThreadHygiene {
    /** Thread name prefixes of pools whose work is throughput, not latency. */
    private static final String[] BACKGROUND = {
            "Worker-Main-",            // Util.backgroundExecutor: meshing, worldgen, lighting, many mod tasks
            "Worker-Bootstrap-",
            "IO-Worker-",              // Util.ioPool: region file IO
            "Download-",               // Util.downloadPool
            "Chunk Render Task Executor", // the common name of renderer mods' meshing threads
            "Worker-Deferred-",        // the two-phase load's background pool, busy while the title screen is up
            "Antimatter builder",      // sections (modern/Builders)
            "Antimatter prefetch",     // class prefetch
            "Antimatter mixin read"    // Mixin read-ahead
    };

    /** TASK_COMM_LEN - 1 on Linux. */
    static final int COMM_MAX = 15;

    /** The JVM's compilers: up to five threads that work hard whenever something new happens. Those they start later take over their priority. */
    private static final String[] MACHINE = {"C2 Compiler", "C1 Compiler"};
    private static final int SCHED_IDLE = 5;
    /**
     * Workers get only time nobody else wants (SCHED_IDLE): a core that runs one of them counts as free when the render
     * thread wakes up, and they never cut in on it. With a nice value alone it may wait up to 4 ms for its turn. On few
     * cores the workers would get too little that way, there it stays at the nice value.
     */
    private static final boolean IDLE = Runtime.getRuntime().availableProcessors() >= 8;
    private static final int MACHINE_NICE = 5;
    private static volatile int idle;
    /** This many of the game's workers keep their normal turn, so land comes also while other programs use the whole processor. */
    private static final int STEADY = Math.max(2, Runtime.getRuntime().availableProcessors() / 4);
    private static int steady;

    private static final Map<Integer, Integer> LINUX_ORIG = new HashMap<>();
    private static final Map<Thread, Integer> JAVA_ORIG = new HashMap<>();
    private static volatile boolean started;
    private static volatile boolean nativeOk;
    private static volatile String status = "not started";
    private static volatile int adjusted;
    private static volatile int sweeps;
    private static Libc libc;

    interface Libc extends com.sun.jna.Library {
        int sched_getaffinity(int tid, long size, long[] cpus);
        int sched_setaffinity(int tid, long size, long[] cpus);
        int setpriority(int which, int who, int prio);
        int sched_setscheduler(int tid, int policy, int[] priority);
        com.sun.jna.NativeLong syscall(com.sun.jna.NativeLong number, Object... args);
    }

    private ThreadHygiene() {
    }

    public static synchronized void start() {
        if (started || !Feature.THREAD_HYGIENE.on()) {
            return;
        }
        started = true;
        boolean linux = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("linux");
        if (linux) {
            try {
                libc = com.sun.jna.Native.load("c", Libc.class);
                nativeOk = true;
            } catch (Throwable t) {
                status = "no libc access (" + t.getClass().getSimpleName() + "), off";
                Log.info("Thread hygiene: " + status);
                return;
            }
        }
        Thread t = new Thread(ThreadHygiene::loop, "Antimatter thread hygiene");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void loop() {
        if (nativeOk) {
            // The sweeper itself is background work.
            libc.setpriority(0, 0, 10);
        }
        while (Feature.THREAD_HYGIENE.on()) {
            try {
                sweep();
                sweeps++;
                // pools grow while the game loads and a world opens; after that a slow look is enough (each sweep
                // reads every thread's name from /proc: 0.4 MB/s of garbage at a 2 s period on a weak computer)
                Thread.sleep(sweeps < 10 ? 500 : sweeps < 40 ? 2000 : 10_000);
            } catch (InterruptedException e) {
                return;
            } catch (Throwable t) {
                Guard.fail(Feature.THREAD_HYGIENE, t);
                revert();
                return;
            }
        }
        revert();
    }

    /** The calling thread works in the background from its first moment on, not from the next sweep. */
    public static void lower() {
        if (!nativeOk || !Feature.THREAD_HYGIENE.on()) return;
        int base = niceOf(Path.of("/proc/self"));
        libc.setpriority(0, 0, Math.min(19, Math.max(0, base) + Config.workerNice));
    }

    static boolean background(String name) {
        for (String p : BACKGROUND) {
            if (name.startsWith(p)) {
                return true;
            }
        }
        return false;
    }

    /** Linux keeps only the first 15 bytes of a thread name in {@code comm}, so longer prefixes match truncated. */
    static boolean backgroundComm(String comm) {
        for (String p : BACKGROUND) {
            if (comm.startsWith(p.length() > COMM_MAX ? p.substring(0, COMM_MAX) : p)) {
                return true;
            }
        }
        return false;
    }

    private static boolean machine(String comm) {
        for (String p : MACHINE) if (comm.startsWith(p)) return true;
        return false;
    }

    private static synchronized void sweep() throws IOException {
        if (nativeOk) {
            sweepLinux();
        } else {
            sweepJava();
        }
        status = String.format("%d background threads at %s", adjusted,
                nativeOk ? "nice +" + Config.workerNice + (idle > 0 ? ", only in idle time" : "") : "below normal priority");
        if (!placed.isEmpty()) status += ", " + placed.size() + " chunk workers on "
                + Long.bitCount(workers) + " of " + Long.bitCount(available) + " CPUs";
        if (!compilers.isEmpty()) status += ", " + compilers.size() + " compiler threads on efficiency cores";
    }

    private static volatile boolean playing;
    private static final java.util.Set<Integer> placed = new java.util.HashSet<>();
    private static long available, workers, compilationCores;
    private static final java.util.Set<Integer> compilers = new java.util.HashSet<>();
    private static boolean inspected;

    private static final WorkerLimit playLimit = new WorkerLimit();

    // CPU and integrated graphics share a power budget. Only change the game pool while in a world.
    static final class WorkerLimit {
        private int target;
        private ForkJoinPool limited;
        private int original;

        void enter(ForkJoinPool pool, int limit) {
            if (limited != null || pool.getParallelism() <= limit) return;
            original = pool.setParallelism(limit);
            target = limit;
            limited = pool;
        }

        void leave() {
            ForkJoinPool pool = limited;
            limited = null;
            // Respect limits set by someone else during this session.
            if (pool != null && pool.getParallelism() == target) pool.setParallelism(original);
        }
    }

    /**
     * The game raises its own thread only on processors with more than four threads. On smaller ones it stays at the usual priority, below Java's
     * compilers, and Windows goes by that strictly: while something new is compiled the picture stands still, for up to half a second on two cores
     * (Benchmark reports: nearly all long frames there waited for a turn). Here it gets the priority it has everywhere else. Only in a world and only by the game thread itself: a new thread takes over the priority of its maker, and the world's server is one.
     */
    static final class GameThread {
        private Thread raised;

        void enter(Thread t, int threads) {
            if (raised != null || threads < 2 || threads > ee.vance.antimatter.early.HardwareDefaults.GAME_RAISES_ABOVE || t.getPriority() != Thread.NORM_PRIORITY) return;
            t.setPriority(Thread.MAX_PRIORITY);
            raised = t;
        }

        void leave() {
            Thread t = raised;
            raised = null;
            if (t != null && t.getPriority() == Thread.MAX_PRIORITY) t.setPriority(Thread.NORM_PRIORITY); // whoever set another one keeps it
        }
    }

    private static final GameThread gameThread = new GameThread();

    public static synchronized void playing(boolean active) {
        playing = active;
        if (active && Feature.THREAD_HYGIENE.on() && com.mojang.blaze3d.systems.RenderSystem.isOnRenderThread()) gameThread.enter(Thread.currentThread(), Machine.THREADS);
        else if (!active) gameThread.leave();
        try {
            if (!active || !Feature.THREAD_HYGIENE.on() || !Feature.LIMIT_WORKERS.on()) {
                playLimit.leave();
            } else if (net.minecraft.util.Util.backgroundExecutor().service() instanceof ForkJoinPool pool) {
                playLimit.enter(pool, ee.vance.antimatter.early.HardwareDefaults.workerLimit(Machine.THREADS));
                Log.info("In-world background pool: " + pool.getParallelism() + " workers");
            }
        } catch (RuntimeException | LinkageError e) {
            Log.info("Background worker limit unavailable (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static long mask(int tid) {
        long[] cpus = new long[16];
        if (libc.sched_getaffinity(tid, 128L, cpus) != 0) return 0;
        for (int i = 1; i < cpus.length; i++) if (cpus[i] != 0) return 0;
        return cpus[0];
    }

    private static boolean assign(int tid, long cpus) {
        long[] buf = new long[16];
        buf[0] = cpus;
        return libc.sched_setaffinity(tid, 128L, buf) == 0;
    }

    // On hybrid CPUs the single-thread cores on the shared cache can handle the
    // background pool without competing for either sibling of a foreground core.
    static long sharedWorkers(long allowed, long[] groups, long[] pairs) {
        long singles = 0, siblings = 0, shared = 0;
        for (long rest = allowed; rest != 0; rest &= rest - 1) {
            int cpu = Long.numberOfTrailingZeros(rest);
            long bit = 1L << cpu;
            long group = groups[cpu] & allowed;
            if ((group & bit) == 0) return 0;
            if (group == bit && pairs[cpu] == bit) continue;
            if (shared != 0 && shared != group) return 0;
            shared = group;
            if (pairs[cpu] == bit) {
                singles |= bit;
            } else {
                long mate = pairs[cpu] ^ bit;
                if (Long.bitCount(mate) != 1 || (mate & group) == 0
                        || pairs[Long.numberOfTrailingZeros(mate)] != pairs[cpu]) return 0;
                siblings |= bit;
            }
        }
        if (shared != (singles | siblings) || Long.bitCount(siblings) < 4
                || Long.bitCount(singles) < 8) return 0;
        return singles;
    }

    // On split L3 CPUs, keep two complete physical cores in one group
    // free of the chunk pool. The foreground can still run anywhere.
    static long workerMask(long allowed, long[] groups, long[] pairs) {
        if (Long.bitCount(allowed) < 12) return 0;
        long small = 0;
        for (long rest = allowed; rest != 0; rest &= rest - 1) {
            int cpu = Long.numberOfTrailingZeros(rest);
            long group = groups[cpu] & allowed;
            long pair = pairs[cpu];
            if (Long.bitCount(group) < 4 || group == allowed || Long.bitCount(pair) != 2
                    || (pair & group) != pair || (pair & (1L << cpu)) == 0) return 0;
            int mate = Long.numberOfTrailingZeros(pair ^ (1L << cpu));
            if (pair != pairs[mate] || groups[mate] != groups[cpu]) return 0;
            for (long left = group; left != 0; left &= left - 1) {
                if (groups[Long.numberOfTrailingZeros(left)] != groups[cpu]) return 0;
            }
            if (small == 0 || Long.bitCount(group) < Long.bitCount(small)) small = group;
        }
        long first = pairs[Long.numberOfTrailingZeros(small)];
        long second = pairs[Long.numberOfTrailingZeros(small ^ first)];
        return allowed & ~(first | second);
    }

    private static long bits(Path path) throws IOException {
        return Long.parseUnsignedLong(Files.readString(path).trim().replace(",", ""), 16);
    }

    // Only use the extra pair if it is outside the workers' shared L3
    // and it forms a separate L2 pair. Keep the game workers on L3.
    static long compilerPair(long allowed, long group, long[] groups, long[] pairs) {
        if (group == 0) return 0;
        long rest = allowed & ~groups[Long.numberOfTrailingZeros(group)];
        if (Long.bitCount(rest) != 2) return 0;
        for (long a = rest; a != 0; a &= a - 1) {
            int cpu = Long.numberOfTrailingZeros(a);
            if (pairs[cpu] != (1L << cpu)) return 0;
        }
        return rest;
    }

    private static void inspect() {
        inspected = true;
        try {
            if (com.sun.jna.Native.LONG_SIZE != 8) return;
            available = mask(0);
            if (Long.bitCount(available) < 12) return;
            long[] groups = new long[64], pairs = new long[64];
            for (long todo = available; todo != 0; todo &= todo - 1) {
                int cpu = Long.numberOfTrailingZeros(todo);
                Path dir = Path.of("/sys/devices/system/cpu/cpu" + cpu);
                Path index = dir.resolve("cache/index3");
                pairs[cpu] = bits(dir.resolve("topology/thread_siblings"));
                // Some auxiliary cores have no L3. Leave them outside the shared worker group.
                if (Files.notExists(index) && pairs[cpu] == (1L << cpu)) {
                    groups[cpu] = pairs[cpu];
                    continue;
                }
                if (!Files.readString(index.resolve("level")).trim().equals("3")) return;
                groups[cpu] = bits(index.resolve("shared_cpu_map"));
            }
            workers = sharedWorkers(available, groups, pairs);
            if (workers == 0) workers = workerMask(available, groups, pairs);
            else {
                long rest = compilerPair(available, workers, groups, pairs);
                if (rest == 0) return;
                for (long a = rest; a != 0; a &= a - 1) {
                    int cpu = Long.numberOfTrailingZeros(a);
                    Path cache = Path.of("/sys/devices/system/cpu/cpu" + cpu, "cache/index2/shared_cpu_map");
                    if (bits(cache) != rest) return;
                }
                compilationCores = workers | rest;
            }
        } catch (Exception | LinkageError ignored) {
            // Unknown topology or no affinity API. Priority alone still works.
        }
    }

    private static void place(int tid, boolean active, java.util.Set<Integer> assigned, long group) {
        if (assigned.contains(tid)) {
            if (!active) {
                if (mask(tid) == group) assign(tid, available);
                assigned.remove(tid);
            }
        } else if (active && mask(tid) == available && assign(tid, group)) {
            assigned.add(tid);
        }
    }

    private static void release() {
        release(placed, workers, "Worker-Main-");
        release(compilers, compilationCores, "C2 CompilerThre");
    }

    private static void release(java.util.Set<Integer> assigned, long group, String prefix) {
        for (int tid : assigned) {
            try {
                Path task = Path.of("/proc/self/task/" + tid);
                if (Files.readString(task.resolve("comm")).startsWith(prefix)
                        && mask(tid) == group) assign(tid, available);
            } catch (IOException ignored) {
                // Worker has exited.
            }
        }
        assigned.clear();
    }

    private static void sweepLinux() throws IOException {
        int n = 0;
        if (playing && !inspected) inspect();
        boolean active = playing && workers != 0 && mask(0) == available;
        // Relative to the main (render) thread, so workers spawned by already lowered workers do not sink further.
        int base = niceOf(Path.of("/proc/self"));
        if (base == Integer.MIN_VALUE) {
            base = 0;
        }
        try (Stream<Path> tasks = Files.list(Path.of("/proc/self/task"))) {
            for (Path task : (Iterable<Path>) tasks::iterator) {
                int tid;
                try {
                    tid = Integer.parseInt(task.getFileName().toString());
                } catch (NumberFormatException e) {
                    continue;
                }
                String comm;
                try {
                    comm = Files.readString(task.resolve("comm")).trim();
                } catch (IOException e) {
                    continue; // thread exited
                }
                if (compilationCores != 0 && "C2 CompilerThre".equals(comm)) {
                    place(tid, active, compilers, compilationCores);
                    continue;
                }
                if (!LINUX_ORIG.containsKey(tid) && machine(comm)) {
                    int nice = niceOf(task);
                    if (nice != Integer.MIN_VALUE && nice < Math.min(19, base + MACHINE_NICE)) libc.setpriority(0, tid, Math.min(19, base + MACHINE_NICE));
                    LINUX_ORIG.put(tid, nice);
                }
                if (!backgroundComm(comm)) {
                    continue;
                }
                if (workers != 0 && comm.startsWith("Worker-Main-")) place(tid, active, placed, workers);
                Integer orig = LINUX_ORIG.get(tid);
                int nice = niceOf(task);
                if (orig == null) {
                    if (nice == Integer.MIN_VALUE) {
                        continue;
                    }
                    int target = Math.min(19, base + Config.workerNice);
                    if (nice >= target) {
                        LINUX_ORIG.put(tid, nice); // already low enough (inherited): count it, change nothing
                    } else if (libc.setpriority(0, tid, target) == 0) {
                        LINUX_ORIG.put(tid, nice);
                    }
                    if (comm.startsWith("Worker-Main-") && steady < STEADY) steady++;
                    else if (IDLE && libc.sched_setscheduler(tid, SCHED_IDLE, new int[1]) == 0) idle++;
                }
                if (LINUX_ORIG.containsKey(tid)) {
                    n++;
                }
            }
        }
        // Forget threads that exited (TIDs get reused).
        LINUX_ORIG.keySet().removeIf(tid -> !Files.exists(Path.of("/proc/self/task/" + tid)));
        placed.removeIf(tid -> !Files.exists(Path.of("/proc/self/task/" + tid)));
        compilers.removeIf(tid -> !Files.exists(Path.of("/proc/self/task/" + tid)));
        adjusted = n;
    }

    /** Field 19 of /proc/self/task/TID/stat is the nice value. */
    static int niceOf(Path task) {
        try {
            String stat = Files.readString(task.resolve("stat"));
            int close = stat.lastIndexOf(')');
            String[] f = stat.substring(close + 2).split(" ");
            // f[0] is field 3 (state); nice is field 19.
            return Integer.parseInt(f[19 - 3]);
        } catch (Exception e) {
            return Integer.MIN_VALUE;
        }
    }

    /** Every live platform thread. Unlike getAllStackTraces this does not stop them all to copy their stacks. */
    static Thread[] live() {
        ThreadGroup root = Thread.currentThread().getThreadGroup();
        while (root.getParent() != null) root = root.getParent();
        Thread[] all = new Thread[root.activeCount() + 32];
        int n;
        while ((n = root.enumerate(all, true)) == all.length) all = new Thread[n * 2]; // longer lists are cut without a word
        return java.util.Arrays.copyOf(all, n);
    }

    private static void sweepJava() {
        int n = 0;
        for (Thread t : live()) {
            if (!background(t.getName())) {
                continue;
            }
            if (!JAVA_ORIG.containsKey(t)) {
                JAVA_ORIG.put(t, t.getPriority());
                t.setPriority(Math.min(t.getPriority(), Thread.NORM_PRIORITY - 1));
            }
            n++;
        }
        JAVA_ORIG.keySet().removeIf(t -> !t.isAlive());
        adjusted = n;
    }

    /** Puts every adjusted thread back where the OS allows. */
    public static synchronized void revert() {
        playing(false);
        int back = 0;
        int stuck = 0;
        if (nativeOk) {
            for (Map.Entry<Integer, Integer> e : LINUX_ORIG.entrySet()) {
                if (idle > 0) libc.sched_setscheduler(e.getKey(), 0, new int[1]);
                if (libc.setpriority(0, e.getKey(), e.getValue()) == 0) {
                    back++;
                } else {
                    stuck++;
                }
            }
            release();
            LINUX_ORIG.clear();
        }
        for (Map.Entry<Thread, Integer> e : JAVA_ORIG.entrySet()) {
            e.getKey().setPriority(e.getValue());
            back++;
        }
        JAVA_ORIG.clear();
        adjusted = 0;
        status = "reverted " + back + (stuck > 0 ? ", " + stuck + " stay lowered until restart (no RLIMIT_NICE)" : "");
        Log.info("Thread hygiene: " + status);
    }

    public static String line() {
        if (!Feature.THREAD_HYGIENE.on()) {
            return "Threads: hygiene off" + (started ? " (" + status + ")" : "");
        }
        return "Threads: " + status + ", render thread untouched";
    }
}
