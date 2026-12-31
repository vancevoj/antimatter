package ee.vance.antimatter.boot.cache;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.MixinPatch;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;

/**
 * Runtime proof for the early Mixin patch ({@code boot.mixinFast}): once Mixin is up, every opcode name the memoized
 * {@code Bytecode.getOpcodeName(int)} returns is compared with Mixin's original lookup. Any difference sends every
 * call back to the original for the rest of the session.
 */
public final class MixinPatchCheck {
    static volatile String result = "";

    private MixinPatchCheck() {
    }

    public static void run() {
        try {
            if (!MixinPatch.fastApplied()) {
                return;
            }
            Class<?> bc = Class.forName("org.spongepowered.asm.util.Bytecode", true, org.spongepowered.asm.mixin.Mixins.class.getClassLoader());
            Class<?> names = Class.forName("org.spongepowered.asm.util.AntimatterOpcodeNames", true, bc.getClassLoader());
            MethodHandle memo = Jvm.TRUSTED.findStatic(bc, "getOpcodeName", MethodType.methodType(String.class, int.class));
            MethodHandle orig = Jvm.TRUSTED.findStatic(bc, "getOpcodeName", MethodType.methodType(String.class, int.class, String.class, int.class));
            int differ = 0;
            for (int pass = 0; pass < 2; pass++) {
                for (int op = -2; op <= 300; op++) {
                    String a = (String) memo.invokeExact(op);
                    String b = (String) orig.invokeExact(op, "UNINITIALIZED_THIS", 1);
                    if (!a.equals(b)) {
                        differ++;
                    }
                }
            }
            if (differ > 0) {
                names.getField("off").setBoolean(null, true);
                result = differ + " opcode names differed from Mixin's own lookup; memo off";
                Guard.disable(Feature.BOOT_MIXIN_FAST, result);
            } else {
                result = "every opcode name equal to Mixin's own lookup (-2 to 300, twice)";
            }
            Log.info("Mixin patch check: " + result);
        } catch (Throwable t) {
            result = "check failed: " + t;
            Log.warn("Mixin patch check: " + t);
        }
    }
}
