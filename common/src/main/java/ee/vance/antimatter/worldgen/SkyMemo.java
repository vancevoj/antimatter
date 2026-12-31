package ee.vance.antimatter.worldgen;

/**
 * Sky tops by aquifer cell for one aquifer (one noise chunk, one thread at a time): direct mapped, 64 cells. The noise
 * fill walks cell columns of 4x8x4 blocks and keeps leaving and re-entering the same 16x12x16 aquifer cells, so most
 * lookups hit. A slot holds the full cell coordinates, so a hit is always the same cell.
 */
public final class SkyMemo {
    static final int SIZE = 64;
    private final int[] kx = new int[SIZE];
    private final int[] ky = new int[SIZE];
    private final int[] kz = new int[SIZE];
    private final int[] top = new int[SIZE];
    private final boolean[] used = new boolean[SIZE];
    /** Hits since the last add to {@link AquiferFast#TOP_HITS}. */
    private int hits;

    static int slot(int gx, int gy, int gz) {
        return (gx * 7 + gy * 31 + gz * 13) & (SIZE - 1);
    }

    /** The remembered top of cell (gx, gy, gz), or Integer.MIN_VALUE. */
    public int get(int gx, int gy, int gz) {
        int s = slot(gx, gy, gz);
        if (used[s] && kx[s] == gx && ky[s] == gy && kz[s] == gz) {
            if (++hits == AquiferFast.BATCH) {
                hits = 0;
                AquiferFast.TOP_HITS.add(AquiferFast.BATCH);
            }
            return top[s];
        }
        return Integer.MIN_VALUE;
    }

    public void put(int gx, int gy, int gz, int value) {
        int s = slot(gx, gy, gz);
        kx[s] = gx;
        ky[s] = gy;
        kz[s] = gz;
        top[s] = value;
        used[s] = true;
        AquiferFast.TOPS.increment();
    }
}
