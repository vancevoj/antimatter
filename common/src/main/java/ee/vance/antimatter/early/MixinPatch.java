package ee.vance.antimatter.early;

import java.util.ArrayList;
import java.util.List;

/**
 * Two changes to Mixin's own code, made before Mixin loads the classes involved (the first code a mods-folder jar
 * runs is FML's graphics bootstrap, before ModLauncher starts its transformation services). Each class is read from
 * Mixin's own jar, changed with ASM and defined into Mixin's loader and package, so the loader finds it already
 * loaded when Mixin first asks for it. A class that is already loaded, or that does not have the expected shape, is
 * left alone (Mixin then runs exactly as shipped).
 *
 * <ol>
 * <li>{@code boot.mixinFast}: {@code Bytecode.getOpcodeName(int)} scans {@code Opcodes}' fields by reflection on every
 * call, and Mixin calls it for every instruction of every mixin method it applies (activity names for error
 * messages): 6.3% of all startup CPU on the 174-mod pack. The answer per opcode is memoized: the first call computes
 * it with the original code, later calls return the same string.</li>
 * <li>{@code boot.mixinFixed}: Mixin names its session and its synthetic inner classes with random UUIDs, so every
 * class it touches differs byte for byte between two launches of the same pack, which defeats any cache keyed by
 * class bytes (JDK class data sharing, the AOT cache, the transformed class cache). The session id becomes a
 * constant and an inner class's id a hash of its original name and target. Mixin only needs both unique within one
 * JVM, which they stay.</li>
 * </ol>
 */
public final class MixinPatch {
    private static final List<String> STATUS = new ArrayList<>();

    private MixinPatch() {
    }

    /** What happened, for /antimatter boot. */
    public static synchronized List<String> status() {
        return List.copyOf(STATUS);
    }

    // ------------------------------------------------------------------ opcode names

    // ------------------------------------------------------------------ fixed ids
}
