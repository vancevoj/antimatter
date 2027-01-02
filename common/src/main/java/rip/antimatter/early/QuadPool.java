package rip.antimatter.early;

import java.util.Arrays;
import java.lang.ref.WeakReference;

/** A collision only replaces an entry. Equality always checks every word. */
public final class QuadPool {
    @SuppressWarnings("unchecked")
    private static final WeakReference<int[]>[] data=new WeakReference[32768];
    private QuadPool() {}
    public static synchronized int[] same(int[] vertices) {
        int h=Arrays.hashCode(vertices);
        int slot=(h^(h>>>16))&(data.length-1);
        WeakReference<int[]> ref=data[slot];
        int[] old=ref==null?null:ref.get();
        if (old!=null && Arrays.equals(old,vertices)) return old;
        data[slot]=new WeakReference<>(vertices);
        return vertices;
    }
}
