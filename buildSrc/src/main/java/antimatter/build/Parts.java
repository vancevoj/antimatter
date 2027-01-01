package antimatter.build;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/** An edition is the folder {@code common} and every folder with its name in it: {@code fabric}, {@code fabric-and-neoforge} and so on. */
public final class Parts {
    /** What a build leaves in the folder of an edition. */
    private static final Set<String> KEEP = Set.of("build", ".gradle", "logs", "run");

    private Parts() {
    }

    public static List<Path> of(Path root, String edition) {
        try (Stream<Path> all = Files.list(root)) {
            return all.filter(Files::isDirectory).filter(d -> d.getFileName().toString().equals("common") || List.of(d.getFileName().toString().split("-and-")).contains(edition)).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Puts an edition together. Only what has changed is copied, and what is no longer there goes. */
    public static void join(Path root, String edition, Path to) {
        Map<String, Path> want = new TreeMap<>();
        for (Path d : of(root, edition)) {
            for (Path f : Tools.files(d)) {
                Path other = want.put(Tools.name(d, f), f);
                if (other != null) throw new IllegalStateException("There is one too many for " + edition + ": " + root.relativize(other) + " and " + root.relativize(f));
            }
        }
        Tools.make(to);
        try (Stream<Path> old = Files.list(to)) {
            for (Path top : old.filter(p -> !KEEP.contains(p.getFileName().toString())).toList()) {
                for (Path f : Files.isDirectory(top) ? Tools.files(top) : List.of(top)) if (!want.containsKey(Tools.name(to, f))) Files.delete(f);
            }
            for (Map.Entry<String, Path> e : want.entrySet()) {
                Path t = to.resolve(e.getKey());
                if (!Files.exists(t) || Files.mismatch(e.getValue(), t) >= 0) Tools.copy(e.getValue(), t);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Copies the finished jars of an edition to {@code to}. Each has the name of its edition in it. */
    public static List<Path> finished(Path from, String edition, Path to) {
        try (Stream<Path> all = Files.list(from)) {
            return all.filter(f -> f.getFileName().toString().matches("antimatter-.*\\d\\.\\d.*\\.jar")).sorted().map(f -> {
                String name = f.getFileName().toString();
                Path t = to.resolve(name.contains(edition) ? name : name.replaceFirst("^(antimatter(?:-shaders)?)-", "$1-" + edition + "-"));
                Tools.copy(f, t);
                return t;
            }).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
