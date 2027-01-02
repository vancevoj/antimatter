package rip.antimatter.land;

import java.util.ArrayList;
import java.util.List;

/** The game uses one static pool of temporary biome arrays for the whole JVM.
 * A land worker may neither reset it nor borrow a buffer still in use by another thread. */
public final class LandWorker extends Thread {
    private final List<int[]> arrays = new ArrayList<>();
    private int used;

    LandWorker(int index, Runnable job) {
        super(job, "Antimatter distant land " + index);
        setDaemon(true);
        rip.antimatter.frame.Workers.background(this);
    }

    public int[] take(int size) {
        int n = Math.max(256, size);
        if (used == arrays.size()) arrays.add(new int[n]);
        else if (arrays.get(used).length < n) arrays.set(used, new int[n]);
        return arrays.get(used++);
    }

    public void reset() { used = 0; }

    static boolean isolated() {
        Thread t = Thread.currentThread();
        if (!(t instanceof LandWorker)) return false;
        LandWorker w = (LandWorker) t;
        w.reset();
        int[] check = net.minecraft.world.gen.layer.IntCache.getIntCache(32);
        boolean ok = w.used == 1 && w.arrays.get(0) == check;
        w.reset();
        return ok;
    }
}
