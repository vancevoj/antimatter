package ee.vance.antimatter.events;

import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Defines the dispatcher templates ({@link Counting}, {@link Routed}) as hidden classes from their own class files.
 * The JVM leaves hidden frames out of stack traces, like the bus's own generated listeners, so a listener's crash
 * report names that listener's mod, never Antimatter, exactly as without it.
 */
final class Hidden {
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
    private static final Map<Class<?>, MethodHandle> CTORS = new ConcurrentHashMap<>();

    private Hidden() {
    }

    static Object create(Class<?> template, MethodType ctor, Object... args) throws ReflectiveOperationException {
        MethodHandle h = CTORS.get(template);
        if (h == null) {
            byte[] bytes;
            try (InputStream in = template.getResourceAsStream(template.getSimpleName() + ".class")) {
                if (in == null) {
                    throw new ClassNotFoundException(template.getName() + " class file");
                }
                bytes = in.readAllBytes();
            } catch (java.io.IOException e) {
                throw new ClassNotFoundException(template.getName(), e);
            }
            MethodHandles.Lookup l = LOOKUP.defineHiddenClass(bytes, true);
            h = l.findConstructor(l.lookupClass(), ctor);
            CTORS.put(template, h);
        }
        try {
            return h.invokeWithArguments(args);
        } catch (ReflectiveOperationException | RuntimeException | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }
}
