package rip.antimatter.memory;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** The lazy top level map against what vanilla's eager loop builds: same answers for every Map call. */
class LazyModelsTest {
    private static BakedModel model(String name) {
        return (BakedModel) Proxy.newProxyInstance(BakedModel.class.getClassLoader(), new Class<?>[]{BakedModel.class}, (p, m, a) -> switch (m.getName()) {
            case "toString" -> name;
            case "hashCode" -> System.identityHashCode(p);
            case "equals" -> p == a[0];
            default -> throw new UnsupportedOperationException(m.getName());
        });
    }

    private static ModelResourceLocation key(int i) {
        return new ModelResourceLocation(ResourceLocation.fromNamespaceAndPath("t", "m" + i), i % 3 == 0 ? "inventory" : "facing=north");
    }

    /** n keys; key 7 fails to bake (vanilla leaves it out of the map). */
    private static Map<ModelResourceLocation, Object> top(int n) {
        Map<ModelResourceLocation, Object> top = new HashMap<>();
        for (int i = 0; i < n; i++) {
            top.put(key(i), "unbaked" + i);
        }
        return top;
    }

    private static Function<ModelResourceLocation, BakedModel> baker(Map<ModelResourceLocation, BakedModel> models, AtomicInteger bakes) {
        return k -> {
            bakes.incrementAndGet();
            return models.get(k);
        };
    }

    private static Map<ModelResourceLocation, BakedModel> models(Map<ModelResourceLocation, Object> top) {
        Map<ModelResourceLocation, BakedModel> m = new HashMap<>();
        for (ModelResourceLocation k : top.keySet()) {
            if (!k.equals(key(7))) {
                m.put(k, model(k.toString()));
            }
        }
        return m;
    }

    private static Map<ModelResourceLocation, BakedModel> eager(Map<ModelResourceLocation, Object> top, Map<ModelResourceLocation, BakedModel> models) {
        Map<ModelResourceLocation, BakedModel> m = new HashMap<>();
        top.forEach((k, u) -> {
            BakedModel b = models.get(k);
            if (b != null) {
                m.put(k, b);
            }
        });
        return m;
    }

    /** No Man's Land does this at the start: for one model it asks for others. HashMap itself refuses that as soon as the question puts something into the map. */
    @Test
    void oneModelIsMadeOfOthers() {
        var top = top(50);
        var models = models(top);
        var eager = eager(top, models);
        var lazy = new LazyModels.BakedMap(null, top, baker(models, new AtomicInteger()), () -> { });
        for (var map : List.of(eager, lazy)) {
            assertSame(models.get(key(3)), map.computeIfPresent(key(1), (k, v) -> map.get(key(3))));
            assertSame(models.get(key(4)), map.compute(key(2), (k, v) -> map.get(key(4))));
            assertSame(models.get(key(6)), map.merge(key(5), models.get(key(9)), (a, b) -> map.get(key(6))));
            assertSame(models.get(key(8)), map.computeIfAbsent(key(99), k -> map.get(key(8))));
            assertNull(map.computeIfPresent(key(10), (k, v) -> map.get(key(7))));
            assertNull(map.get(key(10)));
        }
        assertEquals(eager, lazy);
    }

    @Test
    void singleLookupsBakeOnlyWhatIsAsked() {
        var top = top(50);
        var models = models(top);
        AtomicInteger bakes = new AtomicInteger();
        var lazy = new LazyModels.BakedMap(null, top, baker(models, bakes), () -> { });
        var eager = eager(top, models);
        assertSame(eager.get(key(3)), lazy.get(key(3)));
        assertSame(eager.get(key(3)), lazy.get(key(3)));
        assertEquals(1, bakes.get());
        assertNull(lazy.get(key(7)));
        assertFalse(lazy.containsKey(key(7)));
        assertNull(lazy.get(key(999)));
        assertFalse(lazy.containsKey(key(999)));
        BakedModel missing = model("missing");
        assertSame(missing, lazy.getOrDefault(key(7), missing));
        assertSame(eager.getOrDefault(key(4), missing), lazy.getOrDefault(key(4), missing));
        assertEquals(3, bakes.get());
        assertFalse(lazy.full);
    }

    @Test
    void changesGiveVanillaReturnValues() {
        var top = top(50);
        var models = models(top);
        var lazy = new LazyModels.BakedMap(null, top, baker(models, new AtomicInteger()), () -> { });
        var eager = eager(top, models);
        BakedModel w = model("wrapped");
        assertSame(eager.put(key(5), w), lazy.put(key(5), w));
        assertSame(eager.put(key(7), w), lazy.put(key(7), w));
        assertSame(eager.put(key(500), w), lazy.put(key(500), w));
        assertSame(eager.remove(key(6)), lazy.remove(key(6)));
        assertSame(eager.computeIfPresent(key(8), (k, v) -> w), lazy.computeIfPresent(key(8), (k, v) -> w));
        assertSame(eager.computeIfAbsent(key(9), k -> w), lazy.computeIfAbsent(key(9), k -> w));
        assertSame(eager.putIfAbsent(key(10), w), lazy.putIfAbsent(key(10), w));
        assertEquals(eager.replace(key(11), w), lazy.replace(key(11), w));
        assertFalse(lazy.full);
        // Whole-map calls: everything baked, same content.
        assertEquals(eager.size(), lazy.size());
        assertTrue(lazy.full);
        assertEquals(eager, lazy);
        assertEquals(eager.keySet(), lazy.keySet());
        for (var e : eager.entrySet()) {
            assertSame(e.getValue(), lazy.get(e.getKey()));
        }
    }

    @Test
    void iterationOrderIsVanillasWhenNothingChanged() {
        var top = top(2000);
        var models = models(top);
        var lazy = new LazyModels.BakedMap(null, top, baker(models, new AtomicInteger()), () -> { });
        for (int i = 1999; i >= 0; i -= 3) {
            lazy.get(key(i));
        }
        var eager = eager(top, models);
        assertEquals(new ArrayList<>(eager.keySet()), new ArrayList<>(lazy.keySet()));
    }

    @Test
    void changesFillTheSnapshotsFirst() {
        var top = top(20);
        var models = models(top);
        AtomicInteger fills = new AtomicInteger();
        var lazy = new LazyModels.BakedMap(null, top, baker(models, new AtomicInteger()), fills::incrementAndGet);
        lazy.get(key(1));
        assertEquals(0, fills.get());
        lazy.put(key(1), model("x"));
        assertEquals(1, fills.get());
    }

    @Test
    void sixThreadsBakeEachModelOnceAndAgree() throws Exception {
        var top = top(3000);
        var models = models(top);
        AtomicInteger bakes = new AtomicInteger();
        var lazy = new LazyModels.BakedMap(null, top, baker(models, bakes), () -> { });
        Map<ModelResourceLocation, BakedModel> seen = new ConcurrentHashMap<>();
        AtomicInteger wrong = new AtomicInteger();
        List<Thread> ts = new ArrayList<>();
        for (int t = 0; t < 6; t++) {
            int s = t;
            Thread th = new Thread(() -> {
                for (int r = 0; r < 3; r++) {
                    for (int i = 0; i < 3000; i++) {
                        ModelResourceLocation k = key((i * 7 + s * 131) % 3000);
                        BakedModel m = lazy.get(k);
                        if (m != models.get(k)) {
                            wrong.incrementAndGet();
                        }
                        if (m != null) {
                            BakedModel prev = seen.putIfAbsent(k, m);
                            if (prev != null && prev != m) {
                                wrong.incrementAndGet();
                            }
                        }
                    }
                }
            });
            ts.add(th);
            th.start();
        }
        for (Thread th : ts) {
            th.join();
        }
        assertEquals(0, wrong.get());
        assertEquals(3000, bakes.get());
        assertEquals(new LinkedHashMap<>(eager(top, models)), new LinkedHashMap<>(lazy));
    }
}
