package ee.vance.antimatter.frame;

import java.util.Arrays;

/** Render thread. A mod can reorder visible sections without changing the length or calling applyFrustum. */
final class SectionOrder {
    private Object[] last = new Object[0];
    private int size;
    private long generation;

    /** Only reads the packed prefix of the fastutil backing array. Identical references in identical order are required. */
    long observe(Object[] elements, int count) {
        if (size == count) {
            int i = 0;
            while (i < count && last[i] == elements[i]) {
                i++;
            }
            if (i == count) {
                return generation;
            }
        }
        if (last.length < count) {
            last = new Object[Math.max(last.length * 2, count)];
        } else if (size > count) {
            Arrays.fill(last, count, size, null);
        }
        System.arraycopy(elements, 0, last, 0, count);
        size = count;
        return ++generation;
    }

    void clear() {
        Arrays.fill(last, 0, size, null);
        size = 0;
        generation++;
    }
}
