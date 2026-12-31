package ee.vance.antimatter.boot;

import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/** Other mods' patches on the loading code: none without a mod loader. */
public final class MixinScan {
    private MixinScan() { }
    static boolean deferred(String owner, String name) { return false; }
    public static Set<IMixinInfo> mixinsOf(String className) { return Set.of(); }
    public static String check(List<Class<?>> earlyClasses) { return null; }
}
