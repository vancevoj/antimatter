package ee.vance.antimatter.memory;

import it.unimi.dsi.fastutil.objects.Reference2ObjectArrayMap;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.*;

class StateShareTest {
    static Object[] arr(Reference2ObjectArrayMap<?, ?> m, String f) throws Exception {
        Field x = Reference2ObjectArrayMap.class.getDeclaredField(f);
        x.setAccessible(true);
        return (Object[]) x.get(m);
    }

    @Test
    void equalMapsShareArraysAndStayEqual() throws Exception {
        Object a = new Object(), b = new Object(), v1 = new Object(), v2 = new Object();
        Reference2ObjectArrayMap<Object, Object> m1 = new Reference2ObjectArrayMap<>(2), m2 = new Reference2ObjectArrayMap<>(2), m3 = new Reference2ObjectArrayMap<>(2);
        m1.put(a, v1); m1.put(b, v2);
        m2.put(a, v1); m2.put(b, v2);
        m3.put(a, v2); m3.put(b, v2);
        StateShare.values(m1);
        StateShare.values(m2);
        StateShare.values(m3);
        assertSame(arr(m1, "key"), arr(m2, "key"));
        assertSame(arr(m1, "value"), arr(m2, "value"));
        assertSame(arr(m1, "key"), arr(m3, "key"));
        assertNotSame(arr(m1, "value"), arr(m3, "value"));
        assertEquals(m1, m2);
        assertSame(v1, m2.get(a));
        assertSame(v2, m3.get(a));
        // a copy (how vanilla makes neighbour maps) gets its own arrays: writing to it leaves the shared ones alone
        Reference2ObjectArrayMap<Object, Object> copy = new Reference2ObjectArrayMap<>(m1);
        copy.put(a, v2);
        assertSame(v1, m1.get(a));
        assertSame(v1, m2.get(a));
    }

    @Test
    void booleanAndShapeArraysByContent() {
        boolean[] x = {true, false, true}, y = {true, false, true}, z = {false, false, true};
        assertSame(StateShare.bool(x), StateShare.bool(y));
        assertNotSame(StateShare.bool(x), StateShare.bool(z));
        Object s = new Object();
        Object[] p = {s, null}, q = {s, null}, r = {new Object(), null};
        assertSame(StateShare.ref(p), StateShare.ref(q));
        assertNotSame(StateShare.ref(p), StateShare.ref(r));
        assertNull(StateShare.ref(null));
    }

    static final class FakeCache {
        final boolean a;
        final int light;
        final boolean[] sturdy;
        final Object shape;

        FakeCache(boolean a, int light, boolean[] sturdy, Object shape) {
            this.a = a;
            this.light = light;
            this.sturdy = sturdy;
            this.shape = shape;
        }
    }

    @Test
    void cachesShareOnlyWhenEveryFieldMatches() throws Exception {
        Object shape = new Object();
        FakeCache c1 = new FakeCache(true, 15, new boolean[]{true, false}, shape);
        FakeCache c2 = new FakeCache(true, 15, new boolean[]{true, false}, shape);
        FakeCache c3 = new FakeCache(true, 14, new boolean[]{true, false}, shape);
        FakeCache c4 = new FakeCache(true, 15, new boolean[]{true, false}, new Object());
        FakeCache c5 = new FakeCache(true, 15, new boolean[]{false, false}, shape);
        Object s1 = StateShare.cache(c1);
        assertSame(s1, StateShare.cache(c2));
        assertSame(c3, StateShare.cache(c3));
        assertSame(c4, StateShare.cache(c4));
        assertSame(c5, StateShare.cache(c5));
    }

    @Test
    void faceSlicesOncePerShapeAndSide() {
        Object shapeA = new Object(), shapeB = new Object();
        java.util.concurrent.atomic.AtomicInteger made = new java.util.concurrent.atomic.AtomicInteger();
        Object a0 = StateShare.face(shapeA, 0, () -> { made.incrementAndGet(); return new Object(); });
        assertSame(a0, StateShare.face(shapeA, 0, () -> { made.incrementAndGet(); return new Object(); }));
        assertNotSame(a0, StateShare.face(shapeA, 1, Object::new));
        assertNotSame(a0, StateShare.face(shapeB, 0, Object::new));
        assertEquals(1, made.get());
    }
}
