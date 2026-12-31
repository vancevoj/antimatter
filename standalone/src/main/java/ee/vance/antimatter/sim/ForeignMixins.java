package ee.vance.antimatter.sim;

import java.util.Set;

/** Other mods' patches on the simulation: none without a mod loader. */
public final class ForeignMixins {
    private ForeignMixins() { }
    public static String touching(String className, Set<String> methods) { return null; }
    public static String touchingExcept(String className, Set<String> methods, String compatible) { return null; }
    public static String touchingCall(String className, String method, Set<String> calls) { return null; }
    static Set<org.spongepowered.asm.mixin.extensibility.IMixinInfo> mixinsOf(String className) { return Set.of(); }
    public static String exposing(String className, Set<String> fields) { return null; }
}
