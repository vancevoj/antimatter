package ee.vance.antimatter.sim;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * sim.recipes: a synthetic recipe set with the ordering edge cases (duplicate recipes, an always-candidate before and
 * after filed ones, tags shared by many recipes, one input item in several lists, empty inputs, custom ingredients next
 * to plain ones). The candidate scan must give vanilla's first match and vanilla's full match list for every input.
 */
class PostingIndexTest {
    /** One ingredient: a plain one (item set) or a custom test the index cannot see into. */
    record Ing(Object[] items, Predicate<Object> custom) {
        boolean test(Object item) {
            return custom != null ? custom.test(item) : item != null && Arrays.asList(items).contains(item);
        }
    }

    /** A shapeless-like recipe: every ingredient met by its own non-empty stack, no stack left over; or a special one. */
    record Rec(List<Ing> ings, Predicate<Object[]> special) {
        boolean matches(Object[] input) {
            if (special != null) {
                return special.test(input);
            }
            List<Object> stacks = new ArrayList<>();
            for (Object o : input) {
                if (o != null) {
                    stacks.add(o);
                }
            }
            return stacks.size() == ings.size() && assign(0, stacks, new boolean[stacks.size()]);
        }

        private boolean assign(int i, List<Object> stacks, boolean[] used) {
            if (i == ings.size()) {
                return true;
            }
            for (int s = 0; s < stacks.size(); s++) {
                if (!used[s] && ings.get(i).test(stacks.get(s))) {
                    used[s] = true;
                    if (assign(i + 1, stacks, used)) {
                        return true;
                    }
                    used[s] = false;
                }
            }
            return false;
        }

        List<Object[]> keySets() {
            if (special != null) {
                return null;
            }
            List<Object[]> out = new ArrayList<>();
            for (Ing g : ings) {
                if (g.custom == null) {
                    out.add(g.items);
                }
            }
            return out;
        }
    }

    private static final Object[] ITEM = new Object[48];

    static {
        for (int i = 0; i < ITEM.length; i++) {
            ITEM[i] = "item" + i + "@" + System.identityHashCode(new Object());
        }
    }

    private static Object[] items(int... ids) {
        Object[] o = new Object[ids.length];
        for (int i = 0; i < ids.length; i++) {
            o[i] = ITEM[ids[i]];
        }
        return o;
    }

    private static Ing plain(int... ids) {
        return new Ing(items(ids), null);
    }

    private static int[] scan(List<Rec> recs, int[] order, Object[] input, boolean firstOnly) {
        List<Integer> out = new ArrayList<>();
        for (int i : order) {
            if (recs.get(i).matches(input)) {
                out.add(i);
                if (firstOnly) {
                    break;
                }
            }
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    private static int[] all(int n) {
        int[] o = new int[n];
        for (int i = 0; i < n; i++) {
            o[i] = i;
        }
        return o;
    }

    private static int[] candidates(PostingIndex ix, Object[] input) {
        Object[] keys = new Object[input.length];
        int n = 0;
        outer:
        for (Object o : input) {
            if (o == null) {
                continue;
            }
            for (int j = 0; j < n; j++) {
                if (keys[j] == o) {
                    continue outer;
                }
            }
            keys[n++] = o;
        }
        return ix.candidates(keys, n);
    }

    private static void same(List<Rec> recs, PostingIndex ix, Object[] input) {
        int[] cand = candidates(ix, input);
        for (int i = 1; i < cand.length; i++) {
            assertTrue(cand[i - 1] < cand[i], "candidates ascending and distinct");
        }
        assertArrayEquals(scan(recs, all(recs.size()), input, true), scan(recs, cand, input, true), "first match " + Arrays.toString(input));
        assertArrayEquals(scan(recs, all(recs.size()), input, false), scan(recs, cand, input, false), "all matches " + Arrays.toString(input));
    }

    private static PostingIndex index(List<Rec> recs) {
        List<List<Object[]>> sets = new ArrayList<>();
        for (Rec r : recs) {
            sets.add(r.keySets());
        }
        return PostingIndex.build(sets);
    }

    @Test
    void edgeCases() {
        List<Rec> recs = new ArrayList<>();
        // 0: special that matches any two stacks (always a candidate), before everything it shadows
        recs.add(new Rec(List.of(), in -> Arrays.stream(in).filter(o -> o != null).count() == 2 && in[0] == ITEM[7]));
        // 1, 2: duplicate recipes: the first must win
        recs.add(new Rec(List.of(plain(1), plain(2)), null));
        recs.add(new Rec(List.of(plain(1), plain(2)), null));
        // 3: a tag shared by many recipes plus a rare item
        recs.add(new Rec(List.of(plain(10, 11, 12, 13), plain(3)), null));
        // 4..9: the same tag with other items: the tag is the common set, each is filed under its rare one
        for (int i = 0; i < 6; i++) {
            recs.add(new Rec(List.of(plain(10, 11, 12, 13), plain(20 + i)), null));
        }
        // 10: only the tag (filed under every tag item)
        recs.add(new Rec(List.of(plain(10, 11, 12, 13), plain(10, 11, 12, 13)), null));
        // 11: a custom ingredient next to a plain one: filed under the plain one
        recs.add(new Rec(List.of(new Ing(null, o -> o != null && o.toString().startsWith("item3")), plain(4)), null));
        // 12: custom ingredients only: always a candidate
        recs.add(new Rec(List.of(new Ing(null, o -> o == ITEM[5])), null));
        // 13: special after filed ones, matching what 1 matches (1 comes first)
        recs.add(new Rec(List.of(), in -> Arrays.asList(in).contains(ITEM[1])));
        // 14: single item recipe (furnace-like)
        recs.add(new Rec(List.of(plain(6)), null));
        // 15: same single item again later
        recs.add(new Rec(List.of(plain(6)), null));
        PostingIndex ix = index(recs);
        assertEquals(16, ix.size());
        assertEquals(3, ix.alwaysCount());
        Object[][] inputs = {
                {},
                {null, null, null},
                {ITEM[1], ITEM[2]},
                {ITEM[2], null, ITEM[1]},
                {ITEM[7], ITEM[2]},
                {ITEM[7], ITEM[1]},
                {ITEM[11], ITEM[3]},
                {ITEM[3], ITEM[13]},
                {ITEM[10], ITEM[12]},
                {ITEM[10], ITEM[10]},
                {ITEM[12], ITEM[22]},
                {ITEM[33], ITEM[4]},
                {ITEM[5]},
                {ITEM[6]},
                {ITEM[1]},
                {ITEM[1], ITEM[2], ITEM[3]},
                {ITEM[40]},
        };
        for (Object[] in : inputs) {
            same(recs, ix, in);
        }
        // An item no recipe names: only the always list.
        assertArrayEquals(new int[]{0, 12, 13}, candidates(ix, new Object[]{ITEM[40]}));
        // The rare item keeps the list short: 3 is filed under item 3, not under the tag.
        int[] c = candidates(ix, new Object[]{ITEM[3]});
        assertTrue(Arrays.stream(c).noneMatch(i -> i >= 4 && i <= 9), Arrays.toString(c));
    }

    @Test
    void randomSets() {
        Random rnd = new Random(1234);
        for (int round = 0; round < 60; round++) {
            List<Rec> recs = new ArrayList<>();
            int n = 50 + rnd.nextInt(400);
            for (int i = 0; i < n; i++) {
                int kind = rnd.nextInt(20);
                if (kind == 0) {
                    int want = rnd.nextInt(ITEM.length);
                    recs.add(new Rec(List.of(), in -> Arrays.asList(in).contains(ITEM[want])));
                } else if (kind == 1 && i > 0) {
                    recs.add(recs.get(rnd.nextInt(i)));
                } else {
                    int k = 1 + rnd.nextInt(4);
                    List<Ing> ings = new ArrayList<>();
                    for (int j = 0; j < k; j++) {
                        if (rnd.nextInt(12) == 0) {
                            int mod = 2 + rnd.nextInt(3);
                            ings.add(new Ing(null, o -> o != null && o.hashCode() % mod == 0));
                        } else {
                            int size = rnd.nextInt(6) == 0 ? 2 + rnd.nextInt(6) : 1;
                            int base = rnd.nextInt(ITEM.length - size);
                            int[] ids = new int[size];
                            for (int t = 0; t < size; t++) {
                                ids[t] = base + t;
                            }
                            ings.add(plain(ids));
                        }
                    }
                    recs.add(new Rec(ings, null));
                }
            }
            PostingIndex ix = index(recs);
            for (int q = 0; q < 400; q++) {
                Object[] in = new Object[1 + rnd.nextInt(9)];
                if (rnd.nextBoolean()) {
                    // Built from a recipe so many inputs match something.
                    Rec r = recs.get(rnd.nextInt(n));
                    for (int j = 0; j < r.ings().size() && j < in.length; j++) {
                        Ing g = r.ings().get(j);
                        in[j] = g.items() != null ? g.items()[rnd.nextInt(g.items().length)] : ITEM[rnd.nextInt(ITEM.length)];
                    }
                } else {
                    for (int j = 0; j < in.length; j++) {
                        in[j] = rnd.nextInt(3) == 0 ? null : ITEM[rnd.nextInt(ITEM.length)];
                    }
                }
                // shuffle: shapeless order
                for (int j = in.length - 1; j > 0; j--) {
                    int s = rnd.nextInt(j + 1);
                    Object t = in[j];
                    in[j] = in[s];
                    in[s] = t;
                }
                same(recs, ix, in);
            }
        }
    }

    @Test
    void unionKeepsOrderAndDropsDuplicates() {
        assertArrayEquals(new int[]{1, 2, 3, 5, 8, 9}, PostingIndex.union(new int[]{1, 3, 8}, new int[]{2, 3, 5, 8, 9}));
        assertArrayEquals(new int[]{4}, PostingIndex.union(new int[]{}, new int[]{4}));
    }
}
