package rip.antimatter.early;

import java.util.Arrays;
import java.lang.ref.WeakReference;

/** A collision only replaces an entry. Equality always checks every word. */
public final class QuadPool {
    @SuppressWarnings("unchecked")
    private static final WeakReference<int[]>[] data = new WeakReference[4096];
    private QuadPool() {}

    /** Called by the render thread before keeping a copy for the next upload comparison. */
    public static int[] copy(int[] vertices, int length) {
        if (length > 1792 || length < 28) return Arrays.copyOf(vertices, length);
        int h = length;
        for (int i = 0; i + 4 < length; i += 28) {
            h = (h * 31 + vertices[i]) * 31 + vertices[i + 4];
        }
        int slot = (h ^ (h >>> 16)) & (data.length - 1);
        WeakReference<int[]> ref = data[slot];
        int[] old = ref == null ? null : ref.get();
        if (old != null && old.length == length) {
            int i = 0;
            while (i < length && old[i] == vertices[i]) i++;
            if (i == length) return old;
        }
        int[] copy = Arrays.copyOf(vertices, length);
        data[slot] = new WeakReference<>(copy);
        return copy;
    }
}
