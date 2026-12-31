package ee.vance.antimatter.join;

import com.mojang.datafixers.util.Pair;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.OverworldBiomeBuilder;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** join.biomeTree: the sort leaves every node list in vanilla's order, and the box equals vanilla's span, on real and tied points. */
class BiomeTreeTest {
    private static final Class<?> RTREE;
    private static final Method SORT;
    private static final Method SPACE;
    private static final Constructor<?> LEAF;
    private static final Constructor<?> SUBTREE;
    private static final Field PS;

    static {
        try {
            RTREE = Class.forName("net.minecraft.world.level.biome.Climate$RTree");
            SORT = RTREE.getDeclaredMethod("sort", List.class, int.class, int.class, boolean.class);
            SORT.setAccessible(true);
            SPACE = RTREE.getDeclaredMethod("buildParameterSpace", List.class);
            SPACE.setAccessible(true);
            Class<?> leaf = Class.forName("net.minecraft.world.level.biome.Climate$RTree$Leaf");
            LEAF = leaf.getDeclaredConstructor(Climate.ParameterPoint.class, Object.class);
            LEAF.setAccessible(true);
            Class<?> sub = Class.forName("net.minecraft.world.level.biome.Climate$RTree$SubTree");
            SUBTREE = sub.getDeclaredConstructor(List.class);
            SUBTREE.setAccessible(true);
            PS = Class.forName("net.minecraft.world.level.biome.Climate$RTree$Node").getDeclaredField("parameterSpace");
            PS.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static final Function<Object, Climate.Parameter[]> READ = n -> {
        try {
            return (Climate.Parameter[]) PS.get(n);
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    };

    @SuppressWarnings("unchecked")
    private static List<Object> overworldLeaves() throws Exception {
        List<Pair<Climate.ParameterPoint, ResourceKey<Biome>>> points = new ArrayList<>();
        Method add = OverworldBiomeBuilder.class.getDeclaredMethod("addBiomes", Consumer.class);
        add.setAccessible(true);
        add.invoke(new OverworldBiomeBuilder(), (Consumer<Pair<Climate.ParameterPoint, ResourceKey<Biome>>>) points::add);
        List<Object> leaves = new ArrayList<>();
        for (Pair<Climate.ParameterPoint, ResourceKey<Biome>> p : points) {
            leaves.add(LEAF.newInstance(p.getFirst(), p.getSecond()));
        }
        return leaves;
    }

    /** Leaves on a coarse grid: many equal keys on every axis, so the chain and the stability decide most orders. */
    private static List<Object> tiedLeaves(Random r, int n) throws Exception {
        List<Object> leaves = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Climate.Parameter[] ps = new Climate.Parameter[6];
            for (int k = 0; k < 6; k++) {
                long a = (r.nextInt(5) - 2) * 5000L;
                long b = a + r.nextInt(3) * 5000L;
                ps[k] = new Climate.Parameter(a, b);
            }
            Climate.ParameterPoint pt = new Climate.ParameterPoint(ps[0], ps[1], ps[2], ps[3], ps[4], ps[5], r.nextInt(3) * 1000L);
            leaves.add(LEAF.newInstance(pt, i));
        }
        return leaves;
    }

    private static void check(List<Object> nodes, Random r) throws Exception {
        for (int first = 0; first < 7; first++) {
            for (boolean abs : new boolean[]{false, true}) {
                List<Object> shuffled = new ArrayList<>(nodes);
                java.util.Collections.shuffle(shuffled, r);
                List<Object> ref = new ArrayList<>(shuffled);
                SORT.invoke(null, ref, 7, first, abs);
                Object[] ours = BiomeTree.sorted(new ArrayList<>(shuffled), 7, first, abs, READ);
                assertEquals(ref.size(), ours.length);
                for (int i = 0; i < ours.length; i++) {
                    assertSame(ref.get(i), ours[i], "axis " + first + " abs " + abs + " at " + i);
                }
                // the in-place form on an Arrays.asList view, as vanilla's recursion hands it over
                Object[] arr = shuffled.toArray();
                Object[] arr2 = shuffled.toArray();
                SORT.invoke(null, Arrays.asList(arr), 7, first, abs);
                Object[] s2 = BiomeTree.sorted(Arrays.asList(arr2), 7, first, abs, READ);
                assertTrue(Arrays.equals(arr, s2), "asList axis " + first);
            }
        }
        for (int t = 0; t < 200; t++) {
            int from = r.nextInt(nodes.size() - 1);
            int to = Math.min(nodes.size(), from + 2 + r.nextInt(400));
            List<Object> part = nodes.subList(from, to);
            List<Climate.Parameter> ref = (List<Climate.Parameter>) SPACE.invoke(null, part);
            assertEquals(ref, BiomeTree.box(part, READ));
        }
    }

    @Test
    void overworldPointsSortAndBoxLikeVanilla() throws Exception {
        List<Object> leaves = overworldLeaves();
        assertTrue(leaves.size() > 5000, "overworld points: " + leaves.size());
        Random r = new Random(7);
        check(leaves, r);
        // subtrees as vanilla's bucketize makes them (their boxes are what the upper levels sort)
        List<Object> subs = new ArrayList<>();
        for (int i = 0; i + 6 <= leaves.size(); i += 1 + r.nextInt(6)) {
            subs.add(SUBTREE.newInstance(new ArrayList<>(leaves.subList(i, i + 1 + r.nextInt(6)))));
        }
        check(subs, r);
    }

    private static final Method BUILD;
    private static final Field CHILDREN;

    static {
        try {
            BUILD = RTREE.getDeclaredMethod("build", int.class, List.class);
            BUILD.setAccessible(true);
            CHILDREN = Class.forName("net.minecraft.world.level.biome.Climate$RTree$SubTree").getDeclaredField("children");
            CHILDREN.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    /** Two trees are the same: the same leaves at the same places, the same boxes, the same child order. */
    private static int same(Object a, Object b, String at) throws Exception {
        assertSame(a.getClass(), b.getClass(), at);
        if (a.getClass().getSimpleName().equals("Leaf")) {
            assertSame(a, b, at);
            return 1;
        }
        assertTrue(Arrays.equals(READ.apply(a), READ.apply(b)), "box at " + at);
        Object[] ca = (Object[]) CHILDREN.get(a);
        Object[] cb = (Object[]) CHILDREN.get(b);
        assertEquals(ca.length, cb.length, "children at " + at);
        int leaves = 0;
        for (int i = 0; i < ca.length; i++) {
            leaves += same(ca[i], cb[i], at + "/" + i);
        }
        return leaves;
    }

    private static void wholeTree(List<Object> leaves) throws Throwable {
        Object ref = BUILD.invoke(null, 7, new ArrayList<>(leaves));
        Object ours = BiomeTree.build(7, new ArrayList<>(leaves), READ);
        assertEquals(leaves.size(), same(ref, ours, "root"));
    }

    @Test
    void wholeTreesMatchVanilla() throws Throwable {
        wholeTree(overworldLeaves());
        Random r = new Random(5);
        for (int round = 0; round < 8; round++) {
            List<Object> l = tiedLeaves(r, 7 + r.nextInt(round < 4 ? 60 : 4000));
            wholeTree(l);
        }
    }

    @Test
    void tiedPointsSortAndBoxLikeVanilla() throws Exception {
        Random r = new Random(11);
        for (int round = 0; round < 6; round++) {
            check(tiedLeaves(r, 50 + r.nextInt(3000)), r);
        }
    }
}
