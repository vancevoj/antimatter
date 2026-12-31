package ee.vance.antimatter.start;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** While the game's classes are prepared: the window of the first moment hears the mouse in between. Only NeoForge needs it, everywhere else there is nothing to call. */
public final class Breath {
    private static MethodHandle window;
    private static boolean looked;

    private Breath() {
    }

    public static void take() {
        if (!looked) {
            looked = true;
            try {
                window = MethodHandles.publicLookup().findStatic(Class.forName("ee.vance.antimatter.neo.early.EarlyWindow", true, Breath.class.getClassLoader()), "breathe", MethodType.methodType(void.class));
            } catch (ReflectiveOperationException | LinkageError none) {
                window = null;
            }
        }
        if (window == null) return;
        try {
            window.invokeExact();
        } catch (Throwable never) {
            window = null;
        }
    }
}
