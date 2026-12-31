package ee.vance.antimatter.bench;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.List;

/** Antimatter Shaders, if it is there: which pack is on, and another one for a while. The core knows the add-on only by its names. */
final class Addon {
    private static final MethodHandle SELECT, ENABLED, NAME, PROBLEMS, UNAVAILABLE;

    static {
        MethodHandle select = null, enabled = null, name = null, problems = null, not = null;
        try {
            Class<?> c = Class.forName("ee.vance.amshaders.Shaders", false, Addon.class.getClassLoader());
            var l = MethodHandles.publicLookup();
            select = l.findStatic(c, "select", MethodType.methodType(void.class, String.class, boolean.class));
            enabled = l.findStatic(c, "enabled", MethodType.methodType(boolean.class));
            name = l.findStatic(c, "packName", MethodType.methodType(String.class));
            problems = l.findStatic(c, "problems", MethodType.methodType(List.class));
            not = l.unreflect(c.getMethod("unavailable")).asType(MethodType.methodType(Object.class));
        } catch (ReflectiveOperationException | LinkageError | RuntimeException none) {
            select = null;
        }
        SELECT = select;
        ENABLED = enabled;
        NAME = name;
        PROBLEMS = problems;
        UNAVAILABLE = not;
    }

    private Addon() {
    }

    static boolean there() {
        return SELECT != null;
    }

    /** It is there, and nothing keeps it from drawing (another mod that draws the world, a graphics card that is too old). */
    static boolean usable() {
        if (!there()) return false;
        try {
            return UNAVAILABLE == null || (Object) UNAVAILABLE.invokeExact() == null;
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean on() {
        try {
            return there() && (boolean) ENABLED.invokeExact();
        } catch (Throwable t) {
            return false;
        }
    }

    static String pack() {
        try {
            return there() ? (String) NAME.invokeExact() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    static boolean broken() {
        try {
            return there() && !((List<?>) PROBLEMS.invokeExact()).isEmpty();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Render thread. The add-on writes the choice down, so the choice of the player has to come back the same way. */
    static void select(String pack, boolean on) {
        if (!there()) return;
        try {
            SELECT.invokeExact(pack, on);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
