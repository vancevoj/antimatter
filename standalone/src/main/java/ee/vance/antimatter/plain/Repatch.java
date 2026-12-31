package ee.vance.antimatter.plain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;

import java.io.File;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

/**
 * The player switched something that needs other patches than the game jar holds. A second game jar for these settings
 * is made once, next to the installer's files (about five seconds), and this start continues with it. The jar the
 * launcher knows stays as it is, so going back to the old settings costs nothing.
 */
final class Repatch {
    private static final String ONCE = "antimatter.repatched";

    private Repatch() {
    }

    /** Starts the fitting game, or returns false: then the game runs with the patches it has. */
    static boolean start(String[] args) {
        System.setProperty(ONCE, "true");
        try {
            Path me = Plain.jarOf(Repatch.class), work = work(me);
            if (work == null) {
                Log.warn("These settings need new patches, but the installer's files are gone. Install Antimatter again to apply them.");
                return false;
            }
            Path core = work.resolve("antimatter.jar"), names = work.resolve("names.txt"), vanilla = vanilla(work), folder = work.resolve("settings");
            List<Path> addOns = new ArrayList<>();
            if (Files.isDirectory(work.resolve("addons"))) try (Stream<Path> s = Files.list(work.resolve("addons"))) { s.filter(p -> p.toString().endsWith(".jar")).sorted().forEach(addOns::add); }
            MessageDigest d = MessageDigest.getInstance("SHA-256");
            for (Feature f : Feature.values()) d.update((f.name() + f.onAtStart()).getBytes(StandardCharsets.UTF_8));
            d.update((Files.size(me) + " " + Files.getLastModifiedTime(me)).getBytes(StandardCharsets.UTF_8));
            Path game = folder.resolve(HexFormat.of().formatHex(d.digest(), 0, 8) + ".jar");
            List<String> rest = new ArrayList<>(List.of(System.getProperty("java.class.path").split(File.pathSeparator)));
            rest.removeIf(p -> p.isEmpty() || Path.of(p).toAbsolutePath().normalize().equals(me.toAbsolutePath().normalize()));
            Files.createDirectories(folder);
            // Two games may start at once: the second one waits and takes what the first one made.
            try (FileChannel lock = FileChannel.open(folder.resolve("lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                lock.lock();
                if (!Files.isRegularFile(game) && !make(game, core, addOns, names, vanilla, rest)) return false;
            }
            tidy(folder, game);
            List<URL> path = new ArrayList<>();
            path.add(game.toUri().toURL());
            for (String p : rest) path.add(Path.of(p).toUri().toURL());
            ClassLoader own = new URLClassLoader("antimatter", path.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
            Thread.currentThread().setContextClassLoader(own);
            own.loadClass(PlainMain.class.getName()).getMethod("main", String[].class).invoke(null, (Object) args);
            return true;
        } catch (java.lang.reflect.InvocationTargetException game) {
            throw new RuntimeException(game.getCause());
        } catch (Exception e) {
            Log.warn("These settings could not be applied to the game: " + e);
            return false;
        }
    }

    /**
     * The installer's folder for this version. Mojang's launcher: versions/NAME/NAME.jar next to antimatter/VERSION.
     * Prism Launcher and MultiMC: libraries/NAME.jar inside the instance, next to antimatter/VERSION; found from the jar's
     * place, so that a renamed, moved or copied instance keeps working. Any other: -Dantimatter.home=FOLDER.
     */
    static Path work(Path me) {
        List<Path> look = new ArrayList<>();
        String told = System.getProperty("antimatter.home");
        if (told != null) look.add(Path.of(told));
        Path up = me.toAbsolutePath().getParent();
        for (int i = 0; i < 2 && up != null; i++) if ((up = up.getParent()) != null) look.add(up.resolve("antimatter").resolve(Plain.MINECRAFT));
        for (Path p : look) if (Files.isRegularFile(p.resolve("antimatter.jar")) && Files.isRegularFile(vanilla(p))) return p;
        return null;
    }

    /** Mojang's untouched game: next to our files, or where Mojang's launcher keeps it. */
    private static Path vanilla(Path work) {
        Path own = work.resolve("minecraft.jar");
        return Files.isRegularFile(own) ? own : work.resolve("../../versions").resolve(Plain.MINECRAFT).resolve(Plain.MINECRAFT + ".jar").normalize();
    }

    private static boolean make(Path game, Path core, List<Path> addOns, Path names, Path vanilla, List<String> libraries) throws Exception {
        long t = System.nanoTime();
        Files.createDirectories(game.getParent());
        Path in = game.getParent();
        StringBuilder cp = new StringBuilder(from(in, core));
        for (Path p : addOns) cp.append(File.pathSeparator).append(from(in, p));
        for (String p : libraries) cp.append(File.pathSeparator).append(from(in, Path.of(p)));
        Path args = game.resolveSibling("patch.args");
        Files.write(args, ("-Dantimatter.patch=true\n-Dantimatter.gameDir=" + Plain.gameDir().toUri().toASCIIString() + "\n-cp\n" + quoted(cp) + "\n").getBytes(platform()));
        List<String> cmd = new ArrayList<>(List.of(ProcessHandle.current().info().command().orElse(Path.of(System.getProperty("java.home"), "bin", "java").toString()), "@" + args.getFileName()));
        String set = System.getProperty("antimatter.set");
        if (set != null) cmd.add("-Dantimatter.set=" + set);
        cmd.addAll(List.of("ee.vance.antimatter.install.Patcher", "--out", game.getFileName().toString(), "--add", from(in, core)));
        for (Path p : addOns) cmd.addAll(List.of("--add", from(in, p)));
        if (Files.isRegularFile(names)) cmd.addAll(List.of("--names", from(in, names)));
        cmd.add(from(in, vanilla));
        Path log = game.resolveSibling("patch.log");
        int code = new ProcessBuilder(cmd).directory(in.toFile()).redirectErrorStream(true).redirectOutput(log.toFile()).start().waitFor();
        Log.info(code == 0 ? "New patches for these settings made in " + (System.nanoTime() - t) / 100_000_000 / 10.0 + " s" : "These settings could not be applied to the game, see " + log);
        return code == 0;
    }

    /** Keeps the two newest, and on Windows those that another running game still has open. */
    private static void tidy(Path folder, Path now) {
        try (Stream<Path> s = Files.list(folder)) {
            Files.setLastModifiedTime(now, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis()));
            for (Path old : s.filter(p -> p.toString().endsWith(".jar")).sorted(Comparator.comparing((Path p) -> p.toFile().lastModified()).reversed()).skip(2).toList()) old.toFile().delete();
        } catch (java.io.IOException | java.io.UncheckedIOException e) {
            Log.info("Older game jars stay in " + folder + ": " + e);
        }
    }

    /**
     * The way to a file from the folder the patcher runs in. On Windows java.exe reads its command line in the code page
     * of the system and loses every other letter, so a player's name in a path may not appear there; the way
     * from a folder inside Minecraft's (or an instance) to another one holds none. Real paths, because ".." leaves a linked
     * folder on its other side; only another drive needs the full name.
     */
    private static String from(Path in, Path file) {
        try {
            return in.toRealPath().relativize(Files.exists(file) ? file.toRealPath() : file.getParent().toRealPath().resolve(file.getFileName())).toString();
        } catch (IllegalArgumentException | java.io.IOException anotherDrive) {
            return file.toString();
        }
    }

    /** java reads the file with the arguments in the system's own encoding, not in UTF-8. */
    private static java.nio.charset.Charset platform() {
        try {
            return java.nio.charset.Charset.forName(System.getProperty("sun.jnu.encoding", "UTF-8"));
        } catch (IllegalArgumentException unknown) {
            return StandardCharsets.UTF_8;
        }
    }

    private static String quoted(Object path) {
        return '"' + path.toString().replace("\\", "\\\\") + '"';
    }
}
