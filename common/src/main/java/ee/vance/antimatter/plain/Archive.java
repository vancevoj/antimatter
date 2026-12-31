package ee.vance.antimatter.plain;

import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.io.File;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * The classes this game needs, kept in one file Java maps at the next start (made by install/ClassArchive). The installer
 * makes it. When Java did not take it (a newer Java, another memory manager, a launcher the installer does not know) the game
 * has a new one made once it has closed: by a process of its own at the lowest priority, so neither the game nor its end waits.
 * After a setting that needs other patches the game runs from a second jar in a class loader of its own (Repatch), which no archive can
 * serve. The same process then gives that jar to the launcher in place of the old one, and the next start is a direct one again.
 */
public final class Archive {
    private static final String FLAG = "-XX:SharedArchiveFile=";
    /** So often in a row it may be started for the same Java, jar and flags without coming to an end (the PC was switched off meanwhile). */
    private static final int TRIES = 3;
    private static volatile String status = "not set up";
    private static volatile boolean ticked;

    private Archive() {
    }

    /** Early in every start. */
    public static void check() {
        try {
            List<String> given = ManagementFactory.getRuntimeMXBean().getInputArguments();
            String file = null;
            for (String a : given) if (a.startsWith(FLAG)) file = a.substring(FLAG.length());
            if (file == null || file.isEmpty()) return;
            boolean second = second();
            // Java takes the whole file or nothing, and with our flag it looks at no other.
            boolean used = System.getProperty("java.vm.info", "").contains("sharing");
            status = second ? "not possible at this start (new settings), the next one has it again" : used ? "in use" : "not used at this start";
            Path out = Path.of(file).toAbsolutePath().normalize();
            if (used && !second) {
                Files.deleteIfExists(out.resolveSibling("classes.tried")); // should it be damaged one day, it may be made again
                return;
            }
            NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> ticked = true);
            Runtime.getRuntime().addShutdownHook(new Thread(() -> renew(out, given), "Antimatter class archive"));
        } catch (Throwable t) {
            status = t.toString();
        }
    }

    /** Whether this is the second jar, not the one the launcher knows. Settings for one start only do not count. */
    private static boolean second() {
        return Archive.class.getClassLoader() != ClassLoader.getSystemClassLoader() && System.getProperty("antimatter.set") == null;
    }

    private static void renew(Path out, List<String> given) {
        try {
            if (!loaded()) return; // it broke off before the title: nothing of it is worth keeping, least of all its jar
            Path me = jar(Archive.class), work = out.getParent();
            if (!Files.isRegularFile(work.resolve("antimatter.jar"))) return; // no installer has been here
            Path launchers = second() ? jar(ClassLoader.getSystemClassLoader().loadClass(Archive.class.getName())) : me;
            StringBuilder ask = new StringBuilder(out.getFileName().toString()), now = new StringBuilder(System.getProperty("java.vm.version")).append(' ').append(System.getProperty("java.vm.vendor"));
            for (String p : System.getProperty("java.class.path").split(File.pathSeparator)) {
                if (p.isEmpty()) continue;
                Path q = Path.of(p).toAbsolutePath().normalize();
                ask.append("\npath ").append(q);
                now.append('\n').append(q.getFileName()).append(' ').append(Files.size(q)).append(' ').append(Files.getLastModifiedTime(q).toMillis());
            }
            List<String> flags = new ArrayList<>();
            for (String a : given) if (a.startsWith("-XX:") && !a.startsWith(FLAG) || a.startsWith("--")) flags.add(a);
            if (!flags.contains("-XX:+UseZGC") && Runtime.getRuntime().maxMemory() > 30L << 30) flags.add("-XX:-UseCompressedOops");
            for (String f : flags) {
                ask.append("\nflag ").append(f);
                if (f.startsWith("-XX:+Use") || f.startsWith("-XX:-Use")) now.append('\n').append(f);
            }
            if (!launchers.equals(me)) now.append("\ninstead ").append(me.getFileName());
            // For the same Java, jars and flags once is enough: when Java still does not take it, another one would not help either.
            Path tried = work.resolve("classes.tried"), made = work.resolve("classes.made");
            String text = now.toString();
            int n = 0;
            if (Files.isRegularFile(tried)) {
                String[] before = Files.readString(tried).split("\n", 2);
                if (before.length == 2 && before[1].equals(text)) n = Integer.parseInt(before[0]);
            }
            if (n >= TRIES || n > 0 && Files.exists(made)) return;
            Files.deleteIfExists(made);
            Files.writeString(tried, (n + 1) + "\n" + text);
            Files.writeString(work.resolve("classes.ask"), ask);
            List<String> cmd = new ArrayList<>();
            if (File.separatorChar == '/' && Files.isExecutable(Path.of("/usr/bin/nice"))) cmd.addAll(List.of("/usr/bin/nice", "-n", "19"));
            cmd.addAll(List.of(ProcessHandle.current().info().command().orElse(Path.of(System.getProperty("java.home"), "bin", "java").toString()), "-Xmx64M", "-XX:+UseSerialGC", "--enable-native-access=ALL-UNNAMED"));
            // On the command line only names inside this folder: java.exe loses letters outside the system's code page.
            if (!launchers.equals(me)) cmd.addAll(List.of("-Dantimatter.from=" + from(work, me), "-Dantimatter.to=" + from(work, launchers)));
            cmd.addAll(List.of("-cp", "antimatter.jar", Archive.class.getName(), "make"));
            new ProcessBuilder(cmd).directory(work.toFile()).redirectInput(ProcessBuilder.Redirect.from(tried.toFile())).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        } catch (Throwable t) {
            // the game is closing and its log with it; the next start is as long as this one
        }
    }

    private static Path jar(Class<?> c) throws java.net.URISyntaxException { return Path.of(c.getProtectionDomain().getCodeSource().getLocation().toURI()); }

    private static boolean loaded() {
        if (!ticked) return false; // the game's class may not even be there yet, and a closing game is no time to start it
        var game = net.minecraft.client.Minecraft.getInstance();
        return game != null && game.isGameLoadFinished();
    }

    private static String from(Path folder, Path p) {
        try {
            return folder.relativize(p.toAbsolutePath().normalize()).toString();
        } catch (IllegalArgumentException otherDrive) {
            return p.toString();
        }
    }

    /** The process of its own. On Windows it lowers itself, and what it starts inherits that; elsewhere "nice" has done it. */
    public static void main(String[] a) throws Exception {
        if (a.length == 0) return; // ClassArchive looks where this class comes from
        if (File.separatorChar == '\\') {
            try {
                Linker l = Linker.nativeLinker();
                SymbolLookup k = SymbolLookup.libraryLookup("kernel32", Arena.global());
                var self = (MemorySegment) l.downcallHandle(k.find("GetCurrentProcess").orElseThrow(), FunctionDescriptor.of(ValueLayout.ADDRESS)).invoke();
                int idle = 0x40;
                int ok = (int) l.downcallHandle(k.find("SetPriorityClass").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT)).invoke(self, idle);
            } catch (Throwable normal) {
                // it goes on with the usual priority
            }
        }
        String from = System.getProperty("antimatter.from"), to = System.getProperty("antimatter.to");
        if (from != null && to != null && !instead(Path.of(from), Path.of(to))) return;
        // compiled with the installer, for older Java
        Class.forName("ee.vance.antimatter.install.ClassArchive").getMethod("main", String[].class).invoke(null, (Object) a);
    }

    /** On Windows a jar stays locked until the game has really ended. */
    private static boolean instead(Path from, Path to) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            try {
                Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
                return true;
            } catch (NoSuchFileException gone) {
                return false;
            } catch (IOException inUse) {
                Thread.sleep(300);
            }
        }
        return false;
    }

    public static String stats() {
        return "Class archive: " + status;
    }
}
