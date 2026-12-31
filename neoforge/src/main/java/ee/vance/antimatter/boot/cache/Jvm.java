package ee.vance.antimatter.boot.cache;

import java.lang.invoke.MethodHandles;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;

/**
 * Trusted access to loader and Mixin internals without JVM flags: sun.misc.Unsafe (module jdk.unsupported, open to
 * everyone) hands out the JDK's own fully privileged lookup. JDK 21 needs no flag for this; later JDKs warn first
 * (JEP 471) and will need the launch module.
 */
@SuppressWarnings("deprecation")
final class Jvm {
    static final sun.misc.Unsafe U;
    static final MethodHandles.Lookup TRUSTED;

    static {
        try {
            Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            U = (sun.misc.Unsafe) f.get(null);
            Field lf = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
            @SuppressWarnings("deprecation")
            Object base = U.staticFieldBase(lf);
            @SuppressWarnings("deprecation")
            long off = U.staticFieldOffset(lf);
            TRUSTED = (MethodHandles.Lookup) U.getObject(base, off);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private Jvm() {
    }

    static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        return owner.getDeclaredField(name);
    }

    @SuppressWarnings("deprecation")
    static Object get(Object target, Class<?> owner, String name) throws NoSuchFieldException {
        Field f = field(owner, name);
        if (Modifier.isStatic(f.getModifiers())) {
            return U.getObject(U.staticFieldBase(f), U.staticFieldOffset(f));
        }
        return U.getObject(target, U.objectFieldOffset(f));
    }

    static boolean getBoolean(Object target, Class<?> owner, String name) throws NoSuchFieldException {
        return U.getBoolean(target, U.objectFieldOffset(field(owner, name)));
    }

    /** Writes an object field, final or not. */
    static void put(Object target, Class<?> owner, String name, Object value) throws NoSuchFieldException {
        U.putObject(target, U.objectFieldOffset(field(owner, name)), value);
    }

    /** Copies every instance field declared by {@code owner} from one object to another. */
    static void copyFields(Class<?> owner, Object from, Object to) {
        for (Field f : owner.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            long off = U.objectFieldOffset(f);
            Class<?> t = f.getType();
            if (!t.isPrimitive()) {
                U.putObject(to, off, U.getObject(from, off));
            } else if (t == boolean.class) {
                U.putBoolean(to, off, U.getBoolean(from, off));
            } else if (t == int.class) {
                U.putInt(to, off, U.getInt(from, off));
            } else if (t == long.class) {
                U.putLong(to, off, U.getLong(from, off));
            } else {
                throw new IllegalStateException("unexpected field type " + t + " in " + owner);
            }
        }
    }
}
