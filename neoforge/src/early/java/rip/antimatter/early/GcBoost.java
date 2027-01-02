package rip.antimatter.early;

import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The game on a garbage collector that does not stop it ({@code boot.gc}).
 *
 * <p>Java 21 starts Minecraft on G1, which stops every thread for each collection: on a computer with 4 threads and a
 * 2.5 GB heap that was 65 to 87 pauses a minute of 12 to 15 ms (up to 65 ms) in flight, because G1 keeps the heap small
 * and
 * marks the old generation every few seconds. Generational ZGC collects while the game runs: no
 * pause over 1 ms in the same flight. JVM flags are the only way to choose the collector and players never set them,
 * so the jar's earliest code (FML's graphics bootstrap, about a second in) replaces the process with the very same
 * command plus {@code -XX:+UseZGC} ({@code -XX:+ZGenerational} on JDK 21 and 22, where it is not yet the default):
 * {@code execv} in place, so the process id, the environment, stdin, stdout and stderr and the launcher's hold on the
 * process stay exactly as they were.
 *
 * <p>Only where it is known to be safe: Linux and macOS (no {@code execv} on Windows, which stays on G1), the client
 * launched through NeoForge's bootstrap launcher, JDK 21 or newer, a heap of at least 2 GB that leaves the computer
 * enough of its memory ({@link #fits}), no JVM options from the environment, and no collector chosen by the player. A bare {@code -XX:+UseG1GC} is what launchers pass by default
 * (GDLauncher, the official launcher, CurseForge), so it is replaced (its G1 tuning flags stay, ZGC ignores them); any
 * other collector switch (Shenandoah, Parallel, Serial, ZGC itself, a ZGC mode) is kept. The exact new JVM flags are
 * tried with {@code java -version} first; any warning or error keeps the launch as it is. A marker property stops a
 * second relaunch. Off with {@code boot.gc=false} in the config, {@code -Dantimatter.gc=keep} or
 * {@code -Dantimatter.safe=true}. {@code boot.gc=auto}: only on up to 4 hardware threads, or where the last G1 session
 * stopped the game 20 times a minute or more for 8 ms or longer, or 1% of the time ({@link GcHistory}).
 */
public final class GcBoost {
    public static final String KEY = "boot.gc";
    /**
     * On by default on 4 hardware threads or fewer (G1 stops the game there 70 to 90 times a minute for up to 30 ms
     * while it explores, generational ZGC never over 1 ms); elsewhere off, with {@code boot.gc=auto} to decide from
     * this machine's own G1 history.
     */
    public static final boolean DEFAULT_ON = Runtime.getRuntime().availableProcessors() <= 4;
    static final String MARK = "antimatter.gc.relaunched";
    private static final String BOOTSTRAP = "cpw.mods.bootstraplauncher.BootstrapLauncher";
    private static final long MIN_HEAP = 2000L << 20;
    private static final Pattern GC_FLAG = Pattern.compile("-XX:[+-](Use\\w*GC|ZGenerational)\\b.*");
    private static volatile String status = "";

    private GcBoost() {
    }

    /** One line for /antimatter boot. */
    public static String status() {
        return "GC: " + (status.isEmpty() ? "not checked" : status);
    }

    /** Never returns when it relaunches. Never throws. */
    static void maybeRelaunch(String[] arguments) {
        try {
            String why = whyNot(arguments);
            if (why != null) {
                status = "kept " + collector() + ": " + why + String.format(Locale.ROOT, " (checked %.2f s after the JVM started)",
                        ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);
                Instant.log("GC: " + status);
                return;
            }
            List<String> argv = new ArrayList<>(originalArguments());
            String exe = ProcessHandle.current().info().command().orElseThrow();
            // A launcher's default -XX:+UseG1GC goes (with -XX:+UseZGC it is a startup error); its G1 tuning flags stay,
            // ZGC ignores them. Only JVM options, before the main class, are looked at.
            int main = argv.indexOf(BOOTSTRAP);
            boolean dropped = false;
            for (int i = main - 1; i >= 0; i--) {
                if (argv.get(i).equals("-XX:+UseG1GC")) {
                    argv.remove(i);
                    dropped = true;
                }
            }
            int feature = Runtime.version().feature();
            List<String> add = new ArrayList<>();
            add.add("-XX:+UseZGC");
            if (feature < 23) {
                add.add("-XX:+ZGenerational");
            }
            add.add("-D" + MARK + "=" + (feature < 23 ? "generational ZGC" : "ZGC"));
            // boot clocks count from the first process's start, so the relaunch's own cost shows in them
            add.add("-Dantimatter.jvm.t0=" + ManagementFactory.getRuntimeMXBean().getStartTime());
            List<String> full = new ArrayList<>();
            full.add(exe);
            full.addAll(add);
            full.addAll(argv); // every original argument, in its original form and order (less a default -XX:+UseG1GC)
            String flags = String.join(" ", add.subList(0, feature < 23 ? 2 : 1));
            String bad = dryCheck(exe, add, argv.subList(0, argv.indexOf(BOOTSTRAP)));
            if (bad != null) {
                status = "kept " + collector() + ": the JVM refuses " + flags + " with this launch's options (" + bad + ")";
                Instant.log("GC: " + status);
                return;
            }
            status = "relaunching with " + flags + (dropped ? " in place of the launcher's -XX:+UseG1GC" : "");
            Instant.log("GC: " + status + " (was " + collector() + ", heap " + (Runtime.getRuntime().maxMemory() >> 20) + " MB, "
                    + String.format(Locale.ROOT, "%.2f", ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0) + " s after the JVM started)");
            System.out.flush();
            System.err.flush();
            int r = Exec.execv(exe, full.toArray(new String[0]));
            status = "kept " + collector() + ": execv returned " + r;
            Instant.log("GC: " + status);
        } catch (Throwable t) {
            status = "kept " + collector() + ": " + t;
            Instant.log("GC: " + status);
        }
    }

    /**
     * ZGC lets the heap fill up to its limit before it collects, where G1 stays near what the game needs: with a 5 GB
     * limit the same flight took 5.9 GB of memory in all on ZGC and 3.9 GB on G1. With a limit of more than two fifths
     * of the computer's memory too little is left for everything else, and waiting for the disk costs far more than any
     * stop of G1. An unknown amount of memory counts as enough.
     */
    static boolean fits(long ram, long heap) {
        return ram <= 0 || heap <= ram / 5 * 2;
    }

    static String whyNot(String[] arguments) {
        if ("keep".equalsIgnoreCase(System.getProperty("antimatter.gc", ""))) {
            return "-Dantimatter.gc=keep";
        }
        String mode = EarlySettings.get(KEY);
        boolean auto = mode != null && mode.trim().equalsIgnoreCase("auto") && !Boolean.getBoolean("antimatter.safe");
        if (!auto && !EarlySettings.on(KEY, DEFAULT_ON)) {
            return "off by setting";
        }
        if (auto) {
            // only where it pays: few cores, or G1 measured stopping this machine's game often (a fast PC keeps G1 and
            // its startup); the first session on G1 measures
            int cores = Runtime.getRuntime().availableProcessors();
            String verdict = GcHistory.pays();
            if (cores > 4 && (verdict == null || !verdict.startsWith("pays"))) {
                return "auto: " + (verdict == null ? "no G1 session measured yet on " + cores + " hardware threads" : verdict);
            }
        }
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("linux") && !os.contains("mac")) {
            return "no in-place relaunch on " + System.getProperty("os.name");
        }
        if (Runtime.version().feature() < 21) {
            return "JDK " + Runtime.version().feature() + " has no generational ZGC";
        }
        String target = "";
        for (int i = 0; i + 1 < arguments.length; i++) {
            if (arguments[i].equals("--launchTarget")) {
                target = arguments[i + 1];
            }
        }
        if (!target.equals("forgeclient")) {
            return "launch target '" + target + "' (only the production client)";
        }
        String main = System.getProperty("sun.java.command", "").split(" ")[0];
        if (!main.equals(BOOTSTRAP)) {
            // Prism's and MultiMC's entry points read the launch from stdin, which is spent by now
            return "started through " + main + ", not NeoForge's bootstrap launcher";
        }
        for (String a : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            // a bare -XX:+UseG1GC is what launchers pass by default (GDLauncher, the official launcher, CurseForge);
            // any other collector switch is the player's choice and stays
            if (GC_FLAG.matcher(a).matches() && !a.equals("-XX:+UseG1GC")) {
                return "the launch chooses the collector (" + a + ")";
            }
            if (a.startsWith("-agentlib:jdwp") || a.startsWith("-Xrunjdwp") || a.startsWith("-XX:CRaC")) {
                return "the launch sets " + a;
            }
        }
        for (String env : new String[]{"JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"}) {
            String v = System.getenv(env);
            if (v != null && !v.isBlank()) {
                return env + " is set (its options would apply twice)";
            }
        }
        if (Runtime.getRuntime().maxMemory() < MIN_HEAP) {
            return "heap " + (Runtime.getRuntime().maxMemory() >> 20) + " MB, under 2 GB (ZGC wants headroom)";
        }
        long ram = HardwareDefaults.totalRam();
        if (!fits(ram, Runtime.getRuntime().maxMemory())) {
            return "heap " + (Runtime.getRuntime().maxMemory() >> 20) + " MB on a computer with " + (ram >> 20) + " MB (ZGC would fill it)";
        }
        if (ProcessHandle.current().info().command().isEmpty()) {
            return "the java executable is unknown";
        }
        List<String> argv = originalArguments();
        if (!argv.contains(BOOTSTRAP)) {
            return "the original command line is not readable";
        }
        for (String a : argv) {
            // an argument file the launcher may have removed since: the relaunch would not start
            if (a.startsWith("@") && !java.nio.file.Files.isRegularFile(java.nio.file.Path.of(a.substring(1)))) {
                return "the launch's argument file " + a + " is gone";
            }
            if (a.equals(BOOTSTRAP)) {
                break;
            }
        }
        try {
            Class.forName("com.sun.jna.Function", false, GcBoost.class.getClassLoader());
        } catch (Throwable t) {
            return "JNA not available";
        }
        return null;
    }

    /**
     * The exact JVM flags of the relaunch, tried first with {@code -version} (VM options only: no agents, class path
     * or log files): null when the JVM starts cleanly, else what it said.
     */
    static String dryCheck(String exe, List<String> add, List<String> jvmArgs) {
        try {
            List<String> cmd = new ArrayList<>();
            cmd.add(exe);
            for (String a : add) {
                if (a.startsWith("-XX:")) {
                    cmd.add(a);
                }
            }
            for (String a : jvmArgs) {
                if ((a.startsWith("-XX:") || a.startsWith("-Xmx") || a.startsWith("-Xss")) && !a.startsWith("-XX:Flags") && !a.startsWith("-XX:VMOptionsFile")) {
                    cmd.add(a);
                }
            }
            cmd.add("-version");
            // the same JVM with the same flags passed before: not asked again (a JVM start, 0.3 s on a busy machine)
            java.nio.file.Path dir = null;
            try {
                dir = EarlySettings.gameDir();
            } catch (Throwable ignored) {
                // no cache
            }
            java.nio.file.Path mark = dir == null ? null : dir.resolve(".antimatter").resolve("gc-check.txt");
            String key = Integer.toHexString(String.join("\u0000", cmd).hashCode()) + " " + System.getProperty("java.vm.version");
            try {
                if (mark != null && java.nio.file.Files.isRegularFile(mark) && java.nio.file.Files.readString(mark).trim().equals(key)) {
                    return null;
                }
            } catch (Throwable ignored) {
                // ask the JVM
            }
            Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectInput(ProcessBuilder.Redirect.from(new java.io.File("/dev/null"))).start();
            String out = new String(p.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            if (!p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly();
                return "no answer in 20 s";
            }
            String low = out.toLowerCase(Locale.ROOT);
            if (p.exitValue() != 0 || low.contains("warning") || low.contains("error") || low.contains("unrecognized") || low.contains("ignoring")
                    || low.contains("conflict") || low.contains("obsolete") || low.contains("deprecated") || low.contains("multiple garbage")) {
                return out.lines().filter(l -> !l.isBlank() && !l.toLowerCase(Locale.ROOT).startsWith("openjdk") && !l.toLowerCase(Locale.ROOT).startsWith("java version"))
                        .findFirst().orElse("exit " + p.exitValue()).trim();
            }
            try {
                if (mark != null) {
                    java.nio.file.Files.createDirectories(mark.getParent());
                    java.nio.file.Files.writeString(mark, key + "\n");
                }
            } catch (Throwable ignored) {
                // asked again next launch
            }
            return null;
        } catch (Throwable t) {
            return t.toString();
        }
    }

    /**
     * The process's own arguments after the executable, exactly as started. Linux: /proc/self/cmdline, read whole (the
     * JDK's ProcessHandle cuts long command lines; a launcher's is 13 KB). macOS: ProcessHandle (KERN_PROCARGS2).
     */
    static List<String> originalArguments() {
        try {
            java.nio.file.Path p = java.nio.file.Path.of("/proc/self/cmdline");
            if (java.nio.file.Files.isReadable(p)) {
                byte[] b = java.nio.file.Files.readAllBytes(p);
                List<String> out = new ArrayList<>();
                int start = 0;
                for (int i = 0; i < b.length; i++) {
                    if (b[i] == 0) {
                        out.add(new String(b, start, i - start, java.nio.charset.StandardCharsets.UTF_8));
                        start = i + 1;
                    }
                }
                if (start < b.length) {
                    out.add(new String(b, start, b.length - start, java.nio.charset.StandardCharsets.UTF_8));
                }
                return out.isEmpty() ? List.of() : out.subList(1, out.size());
            }
        } catch (Throwable ignored) {
            // below
        }
        return ProcessHandle.current().info().arguments().map(List::of).orElse(List.of());
    }

    private static String collector() {
        for (var gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            String n = gc.getName();
            if (n.startsWith("ZGC")) {
                return "ZGC";
            }
            if (n.startsWith("G1")) {
                return "G1";
            }
        }
        var list = ManagementFactory.getGarbageCollectorMXBeans();
        return list.isEmpty() ? "?" : list.get(0).getName();
    }

    /** execv through JNA (only loaded when used). */
    static final class Exec {
        static int execv(String path, String[] argv) {
            com.sun.jna.Function f = com.sun.jna.Function.getFunction("c", "execv");
            return f.invokeInt(new Object[]{path, new com.sun.jna.StringArray(argv)});
        }
    }
}
