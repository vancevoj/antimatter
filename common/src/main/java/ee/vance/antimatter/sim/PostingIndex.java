package ee.vance.antimatter.sim;

import it.unimi.dsi.fastutil.objects.Reference2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

import java.util.Arrays;
import java.util.List;

/**
 * The candidate list of one recipe type (sim.recipes), free of game types so a unit test can drive it.
 *
 * <p>Every recipe {@code i} (its position in vanilla's order) comes with zero or more key sets. A key set is the set of
 * keys (items) one of its ingredients can be satisfied by; the recipe can only match an input that holds at least one
 * key of every such set. A recipe without key sets (a special recipe, a mod's own recipe class, custom ingredients) can
 * match anything and is always a candidate.
 *
 * <p>One key set per recipe is enough to rule it out, so each recipe files itself under the keys of its rarest set
 * (fewest recipes share those keys). The candidates for an input are then the union of the lists of the keys the input
 * holds and the always list, in ascending position: a subsequence of vanilla's order that still contains every
 * recipe that can match, so the first match in it is vanilla's first match.
 */
public final class PostingIndex {
    private static final int[] NONE = new int[0];
    private final Reference2ObjectOpenHashMap<Object, int[]> postings;
    private final int[] always;
    private final int size;
    private final int keyed;

    private PostingIndex(Reference2ObjectOpenHashMap<Object, int[]> postings, int[] always, int size, int keyed) {
        this.postings = postings;
        this.always = always;
        this.size = size;
        this.keyed = keyed;
    }

    /**
     * {@code sets.get(i)} holds recipe {@code i}'s key sets (each a duplicate-free array of keys compared by identity),
     * or null or an empty list when the recipe is always a candidate.
     */
    public static PostingIndex build(List<List<Object[]>> sets) {
        int n = sets.size();
        // How many recipes name each key in any of their sets: the cost of filing under that key.
        Reference2IntOpenHashMap<Object> uses = new Reference2IntOpenHashMap<>();
        for (List<Object[]> r : sets) {
            if (r == null) {
                continue;
            }
            for (Object[] s : r) {
                for (Object k : s) {
                    uses.addTo(k, 1);
                }
            }
        }
        Reference2ObjectOpenHashMap<Object, int[]> lists = new Reference2ObjectOpenHashMap<>();
        Reference2IntOpenHashMap<Object> fill = new Reference2IntOpenHashMap<>();
        int[] always = new int[n];
        int alwaysN = 0;
        int keyed = 0;
        Object[][] chosen = new Object[n][];
        for (int i = 0; i < n; i++) {
            List<Object[]> r = sets.get(i);
            Object[] best = null;
            long bestCost = Long.MAX_VALUE;
            if (r != null) {
                for (Object[] s : r) {
                    long cost = 0;
                    for (Object k : s) {
                        cost += uses.getInt(k);
                    }
                    if (cost < bestCost) {
                        bestCost = cost;
                        best = s;
                    }
                }
            }
            if (best == null) {
                always[alwaysN++] = i;
                continue;
            }
            chosen[i] = best;
            keyed++;
            for (Object k : best) {
                fill.addTo(k, 1);
            }
        }
        for (Reference2IntOpenHashMap.Entry<Object> e : fill.reference2IntEntrySet()) {
            lists.put(e.getKey(), new int[e.getIntValue()]);
        }
        Reference2IntOpenHashMap<Object> at = new Reference2IntOpenHashMap<>();
        for (int i = 0; i < n; i++) {
            Object[] s = chosen[i];
            if (s == null) {
                continue;
            }
            for (Object k : s) {
                int p = at.getInt(k);
                lists.get(k)[p] = i;
                at.put(k, p + 1);
            }
        }
        lists.trim();
        return new PostingIndex(lists, alwaysN == 0 ? NONE : Arrays.copyOf(always, alwaysN), n, keyed);
    }

    /**
     * Ascending positions of every recipe that can match an input holding exactly the keys {@code keys[0..count)}
     * (distinct, any order). The array may be shared: callers never write to it.
     */
    public int[] candidates(Object[] keys, int count) {
        // The input's own lists first (short), the always list (can be long) merged in once at the end.
        int[] acc = NONE;
        for (int i = 0; i < count; i++) {
            int[] p = postings.get(keys[i]);
            if (p != null) {
                acc = acc.length == 0 ? p : union(acc, p);
            }
        }
        return always.length == 0 ? acc : acc.length == 0 ? always : union(acc, always);
    }

    /** Sorted union of two ascending, duplicate-free arrays. */
    static int[] union(int[] a, int[] b) {
        int[] out = new int[a.length + b.length];
        int i = 0, j = 0, n = 0;
        while (i < a.length && j < b.length) {
            int x = a[i], y = b[j];
            if (x < y) {
                out[n++] = x;
                i++;
            } else if (y < x) {
                out[n++] = y;
                j++;
            } else {
                out[n++] = x;
                i++;
                j++;
            }
        }
        while (i < a.length) {
            out[n++] = a[i++];
        }
        while (j < b.length) {
            out[n++] = b[j++];
        }
        return n == out.length ? out : Arrays.copyOf(out, n);
    }

    /** Recipes in the type. */
    public int size() {
        return size;
    }

    public int alwaysCount() {
        return always.length;
    }
}
