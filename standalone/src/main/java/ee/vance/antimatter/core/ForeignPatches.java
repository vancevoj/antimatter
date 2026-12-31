package ee.vance.antimatter.core;

import java.util.List;
import java.util.Set;

/**
 * Which other mods change a class. Without a mod loader nobody does: the only patches are Antimatter's own and those of
 * the Antimatter Shaders add-on, applied when the game was prepared (see plain.Baked).
 */
public final class ForeignPatches {
    /** Never made here; the shared code reads these fields of other mods' hooks. */
    public record Hit(String mixin, String handler, String desc, String kind, String at, String target, boolean cancellable, boolean boundaryOnly, boolean startOnly) {
        public boolean replacesBody() {
            return true;
        }
    }

    private ForeignPatches() {
    }

    public static String on(String... classNames) { return null; }
    public static String touching(String className, String method) { return null; }
    public static String text(List<Hit> hits) { return null; }
    public static List<Hit> hits(String className, Set<String> methods) { return List.of(); }
    public static String observerExcept(String className, String method, String unreachableDescriptor, Set<String> unrelated) { return null; }
    public static List<String> mutators(String className) { return List.of(); }
}
