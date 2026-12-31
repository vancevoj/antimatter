package ee.vance.antimatter.light;

import it.unimi.dsi.fastutil.longs.AbstractLong2ObjectFunction;
import it.unimi.dsi.fastutil.longs.AbstractLong2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.world.level.chunk.DataLayer;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** light.snapshots: a published map answers exactly what a vanilla clone taken at the same moment answers. */
class LightMapsTest {
    /** Every public method of the plain map is answered by the snapshot itself (no call reaches its empty tables). */
    @Test
    void snapshotCoversEveryMapMethod() {
        List<String> missing = new ArrayList<>();
        for (Class<?> c : new Class<?>[]{Long2ObjectOpenHashMap.class, AbstractLong2ObjectMap.class, AbstractLong2ObjectFunction.class}) {
            for (Method m : c.getDeclaredMethods()) {
                if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers())) {
                    continue;
                }
                try {
                    LightMaps.Snapshot.class.getDeclaredMethod(m.getName(), m.getParameterTypes());
                } catch (NoSuchMethodException e) {
                    missing.add(c.getSimpleName() + "." + m.getName() + java.util.Arrays.toString(m.getParameterTypes()));
                }
            }
        }
        assertTrue(missing.isEmpty(), "not overridden: " + missing);
    }

    /** Every write path of the plain map is followed by the working map's change table (or forces a full copy). */
    @Test
    void journalCoversEveryWritePath() {
        String[] writes = {"put", "remove", "putIfAbsent", "replace", "computeIfAbsent", "computeIfPresent", "compute", "merge",
                "putAll", "clear", "defaultReturnValue", "long2ObjectEntrySet", "keySet", "values"};
        List<String> missing = new ArrayList<>();
        for (Method m : Long2ObjectOpenHashMap.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(m.getModifiers()) || Modifier.isStatic(m.getModifiers()) || m.isBridge()) {
                continue;
            }
            for (String w : writes) {
                if (m.getName().equals(w)) {
                    try {
                        LightMaps.Journal.class.getDeclaredMethod(m.getName(), m.getParameterTypes());
                    } catch (NoSuchMethodException e) {
                        missing.add(m.getName() + java.util.Arrays.toString(m.getParameterTypes()));
                    }
                }
            }
        }
        assertTrue(missing.isEmpty(), "write paths not followed: " + missing);
    }

    private record Pair(Long2ObjectOpenHashMap<DataLayer> snap, Long2ObjectOpenHashMap<DataLayer> ref) {
    }

    private static void same(Pair p, long[] keys, String where) {
        for (long k : keys) {
            assertSame(p.ref.get(k), p.snap.get(k), where + " get " + k);
            assertEquals(p.ref.containsKey(k), p.snap.containsKey(k), where + " containsKey " + k);
        }
    }

    @Test
    void snapshotsMatchVanillaClonesUnderRandomWrites() {
        for (int seed = 1; seed <= 4; seed++) {
            run(seed, seed == 1 ? 40 : 3000, seed == 1 ? 200_000 : 60_000);
        }
    }

    private static void run(long seed, int universe, int ops) {
        Random r = new Random(seed);
        long[] keys = new long[universe];
        for (int i = 0; i < universe; i++) {
            // key 0 is fastutil's special slot; section keys reach it (SectionPos 0, 0, 0)
            keys[i] = i == 0 ? 0L : r.nextLong();
        }
        LightMaps.Journal j = new LightMaps.Journal();
        Long2ObjectOpenHashMap<DataLayer> ref = new Long2ObjectOpenHashMap<>();
        List<Pair> kept = new ArrayList<>();
        long full0 = LightMaps.Journal.fullCopies;
        long delta0 = LightMaps.Journal.deltaCopies;
        for (int op = 0; op < ops; op++) {
            long k = keys[r.nextInt(universe)];
            DataLayer v = new DataLayer();
            switch (r.nextInt(14)) {
                case 0, 1, 2, 3 -> assertSame(ref.put(k, v), j.put(k, v));
                case 4, 5 -> assertSame(ref.remove(k), j.remove(k));
                case 6 -> assertSame(ref.putIfAbsent(k, v), j.putIfAbsent(k, v));
                case 7 -> {
                    DataLayer cur = ref.get(k);
                    assertEquals(ref.replace(k, cur, v), j.replace(k, cur, v));
                }
                case 8 -> assertSame(ref.replace(k, v), j.replace(k, v));
                case 9 -> {
                    boolean drop = r.nextBoolean();
                    assertSame(ref.compute(k, (a, b) -> drop ? null : v), j.compute(k, (a, b) -> drop ? null : v));
                }
                case 10 -> assertSame(ref.computeIfPresent(k, (a, b) -> null), j.computeIfPresent(k, (a, b) -> null));
                case 11 -> assertSame(ref.merge(k, v, (a, b) -> b), j.merge(k, v, (a, b) -> b));
                case 12 -> {
                    DataLayer cur = ref.get(k);
                    assertEquals(ref.remove(k, cur), j.remove(k, cur));
                }
                default -> {
                    if (r.nextInt(50) == 0) {
                        j.keySet(); // a view: the next publish must be a full copy
                    }
                    Pair p = new Pair(j.clone(), ref.clone());
                    same(p, keys, "fresh");
                    if (kept.size() < 64) {
                        kept.add(p);
                    } else {
                        kept.set(r.nextInt(64), p);
                    }
                }
            }
        }
        // published maps never change afterwards
        for (Pair p : kept) {
            same(p, keys, "later");
        }
        // any other call answers from a plain copy with the same entries
        for (int i = 0; i < Math.min(8, kept.size()); i++) {
            Pair p = kept.get(i);
            assertEquals(p.ref.size(), p.snap.size());
            assertEquals(p.ref.keySet(), p.snap.keySet());
            assertEquals(p.ref, p.snap);
            same(p, keys, "flat");
        }
        assertTrue(LightMaps.Journal.deltaCopies > delta0, "no change-table publish");
        assertTrue(LightMaps.Journal.fullCopies > full0, "no full copy");
    }
}
