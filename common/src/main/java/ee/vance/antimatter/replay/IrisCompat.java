package ee.vance.antimatter.replay;

import java.lang.reflect.Method;

/** Iris through reflection only (no compile dependency). */
final class IrisCompat {
    private static boolean tried;
    private static Object api;
    private static Method inUse;

    private IrisCompat() {
    }

    static boolean shaderPackInUse() {
        if (!tried) {
            tried = true;
            try {
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                api = c.getMethod("getInstance").invoke(null);
                inUse = c.getMethod("isShaderPackInUse");
            } catch (Throwable t) {
                api = null;
            }
        }
        if (api == null) {
            return false;
        }
        try {
            return (Boolean) inUse.invoke(api);
        } catch (Throwable t) {
            return true;
        }
    }
}
