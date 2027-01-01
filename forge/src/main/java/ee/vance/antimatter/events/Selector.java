package ee.vance.antimatter.events;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/** Reads the routing key: the final field a proven-pure getter returns (same value, no call). */
public final class Selector {
    public final Field field;
    private final MethodHandle get;

    private Selector(Field field, MethodHandle get) {
        this.field = field;
        this.get = get;
    }

    static Selector of(Object selector) {
        Field f = (Field) selector;
        try {
            f.setAccessible(true);
            MethodHandle h = MethodHandles.lookup().unreflectGetter(f).asType(MethodType.methodType(Object.class, Object.class));
            return new Selector(f, h);
        } catch (Throwable t) {
            return null;
        }
    }

    public Object get(Object event) throws Throwable {
        return (Object) get.invokeExact(event);
    }

    @Override
    public String toString() {
        return field.getDeclaringClass().getSimpleName() + "." + field.getName();
    }
}
