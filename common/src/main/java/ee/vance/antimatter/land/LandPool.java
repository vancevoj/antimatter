package ee.vance.antimatter.land;

import java.util.Map;
import java.util.TreeMap;

/** Hands out whole pages of the graphics card's land buffer: the smallest gap that fits, and gaps that touch become one. */
public final class LandPool {
    private final TreeMap<Integer, Integer> gaps = new TreeMap<>();
    private int pages, free;

    public LandPool(int pages) {
        grow(pages);
    }

    public int pages() {
        return pages;
    }

    public int free() {
        return free;
    }

    /** First page, or -1 when no gap is large enough. */
    public int take(int count) {
        int best = -1, size = Integer.MAX_VALUE;
        for (Map.Entry<Integer, Integer> e : gaps.entrySet()) {
            if (e.getValue() < count || e.getValue() >= size) continue;
            best = e.getKey();
            size = e.getValue();
            if (size == count) break;
        }
        if (best < 0) return -1;
        gaps.remove(best);
        if (size > count) gaps.put(best + count, size - count);
        free -= count;
        return best;
    }

    public void give(int first, int count) {
        free += count;
        Map.Entry<Integer, Integer> before = gaps.lowerEntry(first), after = gaps.ceilingEntry(first);
        if (before != null && before.getKey() + before.getValue() > first || after != null && first + count > after.getKey()) throw new IllegalStateException("pages given back twice: " + first);
        if (after != null && after.getKey() == first + count) {
            count += after.getValue();
            gaps.remove(after.getKey());
        }
        if (before != null && before.getKey() + before.getValue() == first) {
            first = before.getKey();
            count += before.getValue();
        }
        gaps.put(first, count);
    }

    /** The buffer is larger now: its new end is one more gap. */
    public void grow(int to) {
        if (to <= pages) return;
        int from = pages;
        pages = to;
        give(from, to - from);
    }
}
