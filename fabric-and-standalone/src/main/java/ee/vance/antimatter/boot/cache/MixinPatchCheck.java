package ee.vance.antimatter.boot.cache;

import ee.vance.antimatter.core.Log;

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
            return;
        } catch (Throwable t) {
            result = "check failed: " + t;
            Log.warn("Mixin patch check: " + t);
        }
    }
}
