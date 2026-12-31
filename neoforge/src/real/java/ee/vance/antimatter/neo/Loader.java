package ee.vance.antimatter.neo;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.LoadingModList;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * What NeoForge tells about itself. This folder is compiled first and alone: the rest of Antimatter sees small
 * stand-ins under the names of NeoForge's types, here they are the real ones.
 */
public final class Loader {
    public record Mod(String id, String name, String version, Path file) {
    }

    private Loader() {
    }

    public static String minecraft() {
        return FMLLoader.getCurrent().getVersionInfo().mcVersion();
    }

    public static boolean client() {
        return FMLLoader.getCurrent().getDist() == Dist.CLIENT;
    }

    private static Path gameDir;

    /** Kept, because NeoForge is gone when the game ends, and what is written then still asks. */
    public static Path gameDir() {
        Path d = gameDir;
        return d != null ? d : (gameDir = FMLLoader.getCurrent().getGameDir().toAbsolutePath().normalize());
    }

    private static LoadingModList list() {
        var l = FMLLoader.getCurrentOrNull();
        return l == null ? null : l.getLoadingModList();
    }

    /** Every installed mod, or null when NeoForge has not looked for them yet. */
    public static List<Mod> mods() {
        var l = list();
        return l == null ? null : l.getMods().stream().map(m -> new Mod(m.getModId(), m.getDisplayName(), m.getVersion().toString(), m.getOwningFile().getFile().getFilePath())).toList();
    }

    public static String version(String mod) {
        var f = list().getModFileById(mod);
        return f == null ? "dev" : f.versionString();
    }

    /** The files of every mod, as folders to look into. */
    public static void roots(Consumer<Path> out, Consumer<String> unreadable) {
        for (var f : list().getModFiles()) {
            try {
                f.getFile().getContents().getContentRoots().forEach(out);
            } catch (Throwable t) {
                unreadable.accept(f.getFile().getFileName());
            }
        }
    }

    /** Which packages belong to which mod. */
    public static void packages(BiConsumer<String, Set<String>> out) {
        for (var f : list().getModFiles()) {
            try {
                Set<String> packages = new HashSet<>();
                f.getFile().getContents().visitContent((path, resource) -> {
                    int slash = path.lastIndexOf('/');
                    if (slash > 0 && path.endsWith(".class") && !path.startsWith("META-INF/")) packages.add(path.substring(0, slash).replace('/', '.'));
                });
                for (var mod : f.getMods()) out.accept(mod.getModId(), packages);
            } catch (Throwable ignored) {
                // that file stays without a name in reports
            }
        }
    }
}
