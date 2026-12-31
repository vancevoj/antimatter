package ee.vance.antimatter.worldgen;

import net.minecraft.data.worldgen.TerrainProvider;
import net.minecraft.util.CubicSpline;
import net.minecraft.util.ToFloatFunction;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SplineMapTest {
    record Axis(int slot) implements ToFloatFunction<float[]> {
        public float apply(float[] v) { return v[slot]; }
        public float minValue() { return -1; }
        public float maxValue() { return 1; }
    }

    // The package-private game factory computes bounds, including extrapolated ends.
    private static final MethodHandle CREATE = stockFactory();
    private static MethodHandle stockFactory() {
        try {
            var type = CubicSpline.Multipoint.class;
            return MethodHandles.privateLookupIn(type, MethodHandles.lookup()).findStatic(type, "create",
                    MethodType.methodType(type, ToFloatFunction.class, float[].class, List.class, float[].class));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static CubicSpline<float[], Axis> create(Axis axis, float[] locations,
            List<CubicSpline<float[], Axis>> values, float[] derivatives) {
        try {
            return (CubicSpline.Multipoint<float[], Axis>) CREATE.invokeExact(
                    (ToFloatFunction<?>) axis, locations, values, derivatives);
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
    }

    private static List<CubicSpline<float[], Axis>> terrain(boolean amplified) {
        var c = new Axis(0);
        var e = new Axis(1);
        var r = new Axis(2);
        var f = new Axis(3);
        return List.of(TerrainProvider.overworldOffset(c, e, f, amplified),
                TerrainProvider.overworldFactor(c, e, r, f, amplified));
    }

    private static Axis record(List<Axis> seen, Axis axis) {
        seen.add(axis);
        // Repeated references can return different coordinates on successive visits.
        return new Axis((axis.slot() + seen.size()) % 4);
    }

    @Test
    void visitsAndBitsMatchOverworldOffsetAndFactor() {
        Random random = new Random(4106);
        for (boolean amplified : new boolean[]{false, true}) {
            for (var raw : terrain(amplified)) {
                for (var source : List.of(raw, raw.mapAll(a -> a))) {
                    List<Axis> expected = new ArrayList<>(), actual = new ArrayList<>();
                    var original = source.mapAll(axis -> record(expected, axis));
                    var fast = SplineMap.map(source, axis -> record(actual, axis), SplineMapTest::create);
                    assertEquals(expected, actual);
                    assertEquals(original.minValue(), fast.minValue());
                    assertEquals(original.maxValue(), fast.maxValue());
                    for (int i = 0; i < 1024; i++) {
                        float[] input = new float[4];
                        for (int j = 0; j < input.length; ++j) input[j] = random.nextFloat() * 2.5f - 1.25f;
                        assertEquals(Float.floatToRawIntBits(original.apply(input)), Float.floatToRawIntBits(fast.apply(input)));
                    }
                }
            }
        }
    }

    @Test
    void constantChildrenAreSharedOnlyOnImmutableInputs() {
        var source = (CubicSpline.Multipoint<float[], Axis>) CubicSpline.<float[], Axis>builder(new Axis(0))
                .addPoint(-1, 2).addPoint(1, 4).build();
        var out = (CubicSpline.Multipoint<float[], Axis>) SplineMap.map(source, a -> a, SplineMapTest::create);
        assertNotSame(source, out);
        assertSame(source.values(), out.values());
        assertThrows(UnsupportedOperationException.class, () -> out.values().clear());
        var list = new ArrayList<>(source.values());
        var mutable = create(source.coordinate(), source.locations(), list, source.derivatives());
        var copy = (CubicSpline.Multipoint<float[], Axis>) SplineMap.map(mutable, a -> a,
                (a, b, c, d) -> fail("Expected original mapAll"));
        list.clear();
        assertEquals(2, copy.values().size());
    }

    @Test
    void throwingVisitorStopsOnce() {
        var failure = new IllegalStateException();
        int[] count = {0};
        var root = terrain(false).getFirst();
        assertSame(failure, assertThrows(IllegalStateException.class, () -> SplineMap.map(root, axis -> {
            if (++count[0] == 4) throw failure;
            return axis;
        }, SplineMapTest::create)));
        assertEquals(4, count[0]);
    }
}
