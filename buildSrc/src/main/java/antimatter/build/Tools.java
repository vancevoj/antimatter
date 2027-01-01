package antimatter.build;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Files and programs: the small things every step of the build needs. */
final class Tools {
    private final Path java, game;

    /** @param java the folder of the JDK that compiles, the one this version of Minecraft needs */
    Tools(Path java) {
        this(java, java);
    }

    Tools(Path java, Path game) {
        this.java = java;
        this.game = game;
    }

    /** Runs a class with these jars and folders, and returns what it printed. */
    String java(List<Path> with, String main, Object... arguments) {
        List<String> all = new ArrayList<>(List.of("-cp", path(with), main));
        for (Object a : arguments) {
            if (a instanceof Collection<?> c) c.forEach(x -> all.add(x.toString()));
            else all.add(a.toString());
        }
        return run(null, "java", all);
    }

    String run(Path folder, String program, List<String> arguments) {
        List<String> all = new ArrayList<>(List.of(java.resolve("bin").resolve(program).toString()));
        all.addAll(arguments);
        try {
            ProcessBuilder b = new ProcessBuilder(all).redirectErrorStream(true);
            if (folder != null) b.directory(folder.toFile());
            Process p = b.start();
            p.getOutputStream().close();
            String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            if (p.waitFor() != 0) throw new IllegalStateException(program + " failed:\n" + (said.length() > 8000 ? said.substring(0, 6000) + "\n...\n" + said.substring(said.length() - 2000) : said));
            return said;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    /** Compiles into a new folder. */
    Path javac(Path to, List<Path> with, List<Path> sources, String release) {
        delete(to);
        make(to);
        StringBuilder names = new StringBuilder();
        for (Path s : sources) names.append('"').append(s.toString().replace('\\', '/')).append("\"\n");
        Path list = to.resolveSibling(to.getFileName() + ".args");
        write(list, names.toString());
        List<String> all = new ArrayList<>();
        if (release.equals("8")) {
            // This renderer uses Unsafe. Compile against Java 8's real library.
            Path lib = game.resolve("jre/lib");
            if (!Files.exists(lib.resolve("rt.jar"))) lib = game.resolve("lib");
            if (!Files.exists(lib.resolve("rt.jar"))) throw new IllegalStateException("Expected Java 8 at " + game);
            Path base = lib;
            List<Path> boot = files(base, ".jar").stream().filter(f -> f.getParent().equals(base)).toList();
            all.addAll(List.of("-source", "8", "-target", "8", "-bootclasspath", path(boot)));
        } else {
            all.addAll(List.of("--release", release));
        }
        all.addAll(List.of("-g", "-proc:none", "-nowarn", "-Xlint:-options", "-Xmaxerrs", "200", "-encoding", "UTF-8", "-d", to.toString()));
        if (!with.isEmpty()) all.addAll(List.of("-cp", path(with)));
        all.add("@" + list);
        run(null, "javac", all);
        return to;
    }

    private static String path(List<Path> with) {
        return String.join(File.pathSeparator, with.stream().map(Path::toString).toList());
    }

    // ---- files

    /** All files below a folder, in the same order on every computer. */
    static List<Path> files(Path folder, Predicate<String> name) {
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> all = Files.walk(folder)) {
            return all.filter(Files::isRegularFile).filter(f -> name.test(f.getFileName().toString()))
                    .sorted(Comparator.comparing(f -> name(folder, f).replace('/', '\0'))).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<Path> files(Path folder, String end) {
        return files(folder, n -> n.endsWith(end));
    }

    static List<Path> files(Path folder) {
        return files(folder, n -> true);
    }

    /** What a file is called inside a jar. */
    static String name(Path folder, Path file) {
        return folder.relativize(file).toString().replace(File.separatorChar, '/');
    }

    static void delete(Path what) {
        if (!Files.exists(what)) return;
        try (Stream<Path> all = Files.walk(what)) {
            for (Path p : all.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Path make(Path folder) {
        try {
            return Files.createDirectories(folder);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void copy(Path from, Path to) {
        try {
            make(to.getParent());
            Files.copy(from, to, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Everything in a folder, over what is there. */
    static void copyAll(Path from, Path to) {
        for (Path f : files(from)) copy(f, to.resolve(name(from, f)));
    }

    static byte[] bytes(Path file) {
        try {
            return Files.readAllBytes(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static String read(Path file) {
        return new String(bytes(file), StandardCharsets.UTF_8);
    }

    /** The lines of a file, none if it is not there. */
    static List<String> lines(Path file) {
        return Files.exists(file) ? List.of(read(file).split("\\R", -1)) : List.of();
    }

    static Path write(Path file, String text) {
        try {
            make(file.getParent());
            return Files.writeString(file, text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static Path write(Path file, byte[] data) {
        try {
            make(file.getParent());
            return Files.write(file, data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
