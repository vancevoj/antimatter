package ee.vance.antimatter.memory;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;

/**
 * Field access into JDK and loader internals that are not opened to mods (zipfs, union filesystems), without JVM
 * flags: sun.misc.Unsafe is open to everyone on JDK 21 and hands out the JDK's fully privileged lookup.
 * Every caller treats a failure here as "feature off".
 */
@SuppressWarnings({"deprecation", "removal"})
final class Internals {
    static final sun.misc.Unsafe U;
    static final MethodHandles.Lookup TRUSTED;

    static {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            U = (sun.misc.Unsafe) f.get(null);
            Field lf = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
            TRUSTED = (MethodHandles.Lookup) U.getObject(U.staticFieldBase(lf), U.staticFieldOffset(lf));
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Internals() {
    }

    /** Offset of a declared instance field, searching superclasses. */
    static long offset(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                return U.objectFieldOffset(k.getDeclaredField(name));
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(c.getName() + "." + name);
    }

    static Object get(Object o, String name) throws NoSuchFieldException {
        return U.getObjectVolatile(o, offset(o.getClass(), name));
    }

    static int getInt(Object o, String name) throws NoSuchFieldException {
        return U.getIntVolatile(o, offset(o.getClass(), name));
    }

    static boolean getBoolean(Object o, String name) throws NoSuchFieldException {
        return U.getBooleanVolatile(o, offset(o.getClass(), name));
    }

    static void put(Object o, String name, Object v) throws NoSuchFieldException {
        U.putObjectVolatile(o, offset(o.getClass(), name), v);
    }
}
