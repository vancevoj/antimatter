package ee.vance.antimatter.terrain;

/**
 * One GL buffer with first-fit sub-allocation in fixed units (a vertex, or a 2 or 4 byte index). A growable arena grows by
 * copying on the GPU (glCopyBufferSubData, GL 3.1); a fixed one (a vertex page, see Pages) never does and answers -1
 * when nothing fits. Freed ranges coalesce. Render thread only.
 *
 * <p>Uploads and copies use the COPY_READ/COPY_WRITE binding points, which are not vertex array state, so nothing
 * vanilla has bound is disturbed.
 */
final class Arena {
    final int unit;
    int id;
    int capUnits;
    long usedUnits;
    private static int nextGeneration = 1;
    /** Bumped whenever any arena gets, changes or loses its GL buffer (draw commands are checked against sizes again). */
    static int epoch;
    /** Unique per GL buffer this arena ever had (vertex arrays that point at an older buffer must be set up again). */
    int generation = nextGeneration++;
    private int[] fs = new int[16];
    private int[] fl = new int[16];
    private int nf;
    final boolean fixed;
    /** Upper bound on the largest hole in a fixed page. A failed first-fit walk makes it exact. */
    private int fitLimit = Integer.MAX_VALUE;
    /** Last alloc, free or write (nanos): a compaction starts only after a quiet while and stops at the next one. */
    long lastTouch = System.nanoTime();
    /** Compaction in progress (see {@link #startMove}), or null. */
    private Move move;
    /** At most one pending replacement across all pages. Never overlaps a shrink of this arena. */
    private GrowthCopy growth;
    private boolean growthUnavailable;
    private static final int SLICE = 2 << 20;
    static long pacedGrows;
    static long rushedGrows;
    /**
     * The pack stream (a selected shader pack's per vertex data, {@link ExtVertex}): its own GL buffer with the same
     * units as this arena at {@link #sideUnit} bytes each, so a vertex range and a base vertex address both streams
     * alike. Grows, moves and goes with the arena. 0: none (no pack selected).
     */
    int side;
    int sideUnit;

    Arena(int unit, int initialUnits) {
        this(unit, initialUnits, false);
    }

    Arena(int unit, int initialUnits, boolean fixed) {
        this.unit = unit;
        this.fixed = fixed;
        this.capUnits = Math.max(64, initialUnits);
        this.id = TerrainGl.bufCreate((long) capUnits * unit, TerrainGl.STATIC);
        epoch++;
        fs[0] = 0;
        fl[0] = capUnits;
        nf = 1;
        Terrain.STATS.capacityBytes += (long) capUnits * unit;
    }

    /** First fit; grows the buffer when nothing fits (a fixed arena returns -1 instead). Returns the start unit. */
    int alloc(int n) {
        if (fixed && (n > fitLimit || n > capUnits - usedUnits)) return -1;
        touched();
        int at = tryAlloc(n);
        if (at < 0 && fixed) {
            return -1;
        }
        if (at < 0) {
            grow(n);
            at = tryAlloc(n);
            if (at < 0) {
                throw new IllegalStateException("arena grow did not make room for " + n);
            }
        }
        usedUnits += n;
        return at;
    }

    /** First fitting hole, or the complement of the largest length when the entire list was examined. */
    static int fixedFirstFit(int[] lengths, int count, int need) {
        int largest = 0;
        for (int i = 0; i < count; i++) {
            int size = lengths[i];
            if (size >= need) return i;
            largest = Math.max(largest, size);
        }
        return ~largest;
    }

    private int tryAlloc(int n) {
        int i = 0;
        if (fixed) {
            i = fixedFirstFit(fl, nf, n);
            if (i < 0) {
                fitLimit = ~i;
                return -1;
            }
        } else {
            while (i < nf && fl[i] < n) i++;
            if (i == nf) return -1;
        }
        int at = fs[i];
        fs[i] += n;
        fl[i] -= n;
        if (fl[i] == 0) {
            System.arraycopy(fs, i + 1, fs, i, nf - i - 1);
            System.arraycopy(fl, i + 1, fl, i, nf - i - 1);
            nf--;
        }
        return at;
    }

    void free(int start, int n) {
        if (n <= 0) {
            return;
        }
        touched();
        usedUnits -= n;
        int i = 0;
        while (i < nf && fs[i] < start) {
            i++;
        }
        boolean joinPrev = i > 0 && fs[i - 1] + fl[i - 1] == start;
        boolean joinNext = i < nf && start + n == fs[i];
        if (joinPrev && joinNext) {
            fl[i - 1] += n + fl[i];
            System.arraycopy(fs, i + 1, fs, i, nf - i - 1);
            System.arraycopy(fl, i + 1, fl, i, nf - i - 1);
            nf--;
        } else if (joinPrev) {
            fl[i - 1] += n;
        } else if (joinNext) {
            fs[i] = start;
            fl[i] += n;
        } else {
            if (nf == fs.length) {
                fs = java.util.Arrays.copyOf(fs, nf * 2);
                fl = java.util.Arrays.copyOf(fl, nf * 2);
            }
            System.arraycopy(fs, i, fs, i + 1, nf - i);
            System.arraycopy(fl, i, fl, i + 1, nf - i);
            fs[i] = start;
            fl[i] = n;
            nf++;
        }
        // Allocations only shrink holes. A free can only enlarge the one resulting range, including both neighbours.
        if (fixed) fitLimit = Math.max(fitLimit, fl[joinPrev ? i - 1 : i]);
    }

    /** A pack stream of {@code unit} bytes per vertex from now on (contents undefined until written), or none (0). */
    void setSide(int unit) {
        if (unit == sideUnit && (unit == 0) == (side == 0)) {
            return;
        }
        if (move != null) {
            abortMove();
        }
        cancelGrowth();
        if (side != 0) {
            TerrainGl.bufDelete(side);
            Terrain.STATS.capacityBytes -= (long) capUnits * sideUnit;
            side = 0;
        }
        sideUnit = unit;
        if (unit > 0 && id != 0) {
            side = TerrainGl.bufCreate((long) capUnits * unit, TerrainGl.STATIC);
            Terrain.STATS.capacityBytes += (long) capUnits * unit;
        }
        generation = nextGeneration++;
        epoch++;
    }

    /** Render thread: pack stream bytes for the vertices from {@code start} (see {@link #upload}). */
    void uploadSide(int start, long address, long bytes) {
        touched();
        Staging.write(side, (long) start * sideUnit, address, bytes);
    }

    private void grow(int need) {
        if (growth != null) {
            if (growth.bytes / unit - capUnits >= need) {
                rushedGrows++;
                while (!stepGrowth(true)) {
                    // A burst exhausted the old buffer before the planned handover.
                }
                return;
            }
            cancelGrowth(); // unusually large single mesh, use the normal size calculation
        }
        int oldCap = capUnits;
        long want = Math.max((long) oldCap * 2, (long) oldCap + need + (need >> 1));
        if (want * unit > Integer.MAX_VALUE) {
            want = Integer.MAX_VALUE / unit;
            if (want <= oldCap) {
                throw new IllegalStateException("terrain region buffer full");
            }
        }
        int newCap = (int) want;
        int fresh = TerrainGl.bufGrow(id, (long) oldCap * unit, (long) newCap * unit);
        TerrainGl.bufDelete(id);
        id = fresh;
        if (side != 0) {
            int freshSide = TerrainGl.bufGrow(side, (long) oldCap * sideUnit, (long) newCap * sideUnit);
            TerrainGl.bufDelete(side);
            side = freshSide;
            Terrain.STATS.capacityBytes += (long) (newCap - oldCap) * sideUnit;
            Terrain.STATS.growBytes += (long) oldCap * sideUnit;
        }
        publishCapacity(oldCap, newCap);
    }

    private void publishCapacity(int oldCap, int newCap) {
        generation = nextGeneration++;
        capUnits = newCap;
        epoch++;
        Terrain.STATS.capacityBytes += (long) (newCap - oldCap) * unit;
        Terrain.STATS.grows++;
        Terrain.STATS.growBytes += (long) oldCap * unit;
        free(oldCap, newCap - oldCap);
        usedUnits += newCap - oldCap; // free() above subtracted the new tail
    }

    /** Render thread: through staging, never a direct write into a buffer the GPU may be reading (see Staging.write). */
    void upload(int start, long address, long bytes) {
        touched();
        Staging.write(this, start, address, bytes);
        written(start, bytes);
    }

    /** Covers both worker-staged and direct vertex writes while the replacement is in flight. */
    void written(int start, long bytes) {
        if (growth != null) {
            growth.written((long) start * unit, bytes);
        }
    }

    /** Prepare only large, nearly full vertex buffers. Limit extra headroom on large pages. */
    static int expansion(int capacity, long used, int stride) {
        long size = (long) capacity * stride;
        if (size < (12L << 20) || size > (256L << 20) || used * 8 < 7L * capacity) {
            return 0;
        }
        long target = Math.min(Integer.MAX_VALUE / stride, (long) capacity + Math.min(capacity / 2, (64L << 20) / stride));
        return target > capacity ? (int) target : 0;
    }

    boolean startGrowth() {
        if (fixed || side != 0 || move != null || growth != null || growthUnavailable) {
            return false;
        }
        int capacity = expansion(capUnits, usedUnits, unit);
        if (capacity == 0 || !TerrainGl.indirectAndStorage()) {
            return false;
        }
        long size = (long) capacity * unit;
        int target = TerrainGl.bufCreate();
        int zeros = 0;
        try {
            TerrainGl.bufData(target, size, 0, TerrainGl.STATIC);
            // Same wide zero initialization as ordinary growth, bounded to one reusable slice.
            zeros = TerrainGl.bufCreate(SLICE, TerrainGl.STATIC);
            if (TerrainGl.bufSize(target) != size || TerrainGl.bufSize(zeros) != SLICE) {
                growthUnavailable = true; // avoid retrying speculative allocations under memory pressure
                return false;
            }
            growth = new GrowthCopy(id, target, zeros, (long) capUnits * unit, size, SLICE, TerrainGl::bufCopy);
            Terrain.STATS.capacityBytes += size + SLICE;
            return true;
        } finally {
            if (growth == null) {
                TerrainGl.bufDelete(target);
                TerrainGl.bufDelete(zeros);
            }
        }
    }

    /** True when the old buffer can retire, or if a shader switch or page deletion cancelled the work. */
    boolean stepGrowth(boolean urgent) {
        if (growth == null) return true;
        if (!urgent && usedUnits * 4 < 3L * capUnits) {
            cancelGrowth(); // the player left the dense area before the new capacity was needed
            return true;
        }
        if (!growth.step()) return false;
        GrowthCopy done = growth;
        growth = null;
        TerrainGl.bufDelete(done.zeros);
        TerrainGl.bufDelete(id);
        id = done.target;
        Terrain.STATS.capacityBytes -= done.bytes + SLICE;
        pacedGrows++;
        publishCapacity(capUnits, (int) (done.bytes / unit));
        return true;
    }

    private void cancelGrowth() {
        if (growth != null) {
            TerrainGl.bufDelete(growth.target);
            TerrainGl.bufDelete(growth.zeros);
            Terrain.STATS.capacityBytes -= growth.bytes + SLICE;
            growth = null;
        }
    }

    /** Anything that changes what the buffer holds or where: a compaction in progress is dropped. */
    void touched() {
        lastTouch = System.nanoTime();
        if (move != null) {
            abortMove();
        }
    }

    // ---------------------------------------------------------------- compaction (see Pages.compactStep)

    /**
     * A compaction: the live ranges (everything not on the free list) are copied, in their order and packed from 0,
     * into a smaller new buffer over several frames while the old one keeps drawing; nothing in the arena may change
     * meanwhile (any alloc, free or write drops it). Then every holder of a start is remapped and the new buffer
     * replaces the old one: the bytes each section draws are the same, only where they sit changed.
     */
    private static final class Move {
        int newId;
        int newSide;
        int newCap;
        int[] oldStart;
        int[] len;
        int[] newStart;
        int runs;
        int next;
        int usedEnd;
    }

    boolean moving() {
        return move != null;
    }

    /** Units the live ranges would take packed (the used units, counted from the free list). */
    long liveUnits() {
        long free = 0;
        for (int i = 0; i < nf; i++) {
            free += fl[i];
        }
        return capUnits - free;
    }

    void startMove(int newCap) {
        Move m = new Move();
        int cap = 16;
        m.oldStart = new int[cap];
        m.len = new int[cap];
        m.newStart = new int[cap];
        int cursor = 0;
        int packed = 0;
        for (int i = 0; i <= nf; i++) {
            int end = i < nf ? fs[i] : capUnits;
            if (end > cursor) {
                if (m.runs == m.oldStart.length) {
                    m.oldStart = java.util.Arrays.copyOf(m.oldStart, m.runs * 2);
                    m.len = java.util.Arrays.copyOf(m.len, m.runs * 2);
                    m.newStart = java.util.Arrays.copyOf(m.newStart, m.runs * 2);
                }
                m.oldStart[m.runs] = cursor;
                m.len[m.runs] = end - cursor;
                m.newStart[m.runs] = packed;
                packed += end - cursor;
                m.runs++;
            }
            if (i < nf) {
                cursor = fs[i] + fl[i];
            }
        }
        if (packed > newCap) {
            throw new IllegalStateException("compaction target " + newCap + " below live " + packed);
        }
        m.usedEnd = packed;
        m.newCap = newCap;
        m.newId = TerrainGl.bufCreate((long) newCap * unit, TerrainGl.STATIC);
        if (side != 0) {
            m.newSide = TerrainGl.bufCreate((long) newCap * sideUnit, TerrainGl.STATIC);
        }
        move = m;
    }

    /** Copies runs until {@code budgetBytes} are issued; true when every run is copied. */
    boolean stepMove(long budgetBytes) {
        Move m = move;
        long issued = 0;
        while (m.next < m.runs && issued < budgetBytes) {
            int r = m.next;
            long remaining = (long) m.len[r] * unit;
            long take = Math.min(remaining, Math.max(budgetBytes - issued, unit));
            int units = (int) Math.max(1, take / unit);
            TerrainGl.bufCopy(id, (long) m.oldStart[r] * unit, m.newId, (long) m.newStart[r] * unit, (long) units * unit);
            issued += (long) units * unit;
            if (m.newSide != 0) {
                TerrainGl.bufCopy(side, (long) m.oldStart[r] * sideUnit, m.newSide, (long) m.newStart[r] * sideUnit, (long) units * sideUnit);
                issued += (long) units * sideUnit;
            }
            if (units == m.len[r]) {
                m.next++;
            } else {
                // the rest of this run next frame
                m.oldStart[r] += units;
                m.newStart[r] += units;
                m.len[r] -= units;
            }
        }
        Terrain.STATS.compactBytes += issued;
        return m.next >= m.runs;
    }

    /** Free units below each free range (prefix sums of the free list), for {@link #remap}. */
    private long[] freeBelow;

    /**
     * Where a live start unit of the old buffer lands. Live ranges are packed in order, so the new place is the old one
     * minus the free units below it, from the free list as it was when the move started (it cannot have changed since,
     * or the move would have been dropped). Binary search over the free ranges.
     */
    int remap(int oldUnit) {
        if (freeBelow == null) {
            freeBelow = new long[nf + 1];
            for (int i = 0; i < nf; i++) {
                freeBelow[i + 1] = freeBelow[i] + fl[i];
            }
        }
        int lo = 0;
        int hi = nf; // number of free ranges starting below oldUnit
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (fs[mid] < oldUnit) {
                lo = mid + 1;
            } else {
                hi = mid;
            }
        }
        return (int) (oldUnit - freeBelow[lo]);
    }

    /** All runs copied and every holder remapped (through {@link #remap}): the new buffer takes over. */
    void finishMove() {
        Move m = move;
        move = null;
        freeBelow = null;
        TerrainGl.bufDelete(id); // the GL keeps it until the GPU is done with this frame's draws
        Terrain.STATS.capacityBytes -= (long) (capUnits - m.newCap) * unit;
        Terrain.STATS.compactedBytes += (long) (capUnits - m.newCap) * unit;
        Terrain.STATS.compactions++;
        id = m.newId;
        if (side != 0) {
            TerrainGl.bufDelete(side);
            Terrain.STATS.capacityBytes -= (long) (capUnits - m.newCap) * sideUnit;
            side = m.newSide;
        }
        generation = nextGeneration++;
        capUnits = m.newCap;
        epoch++;
        nf = 0;
        if (m.newCap > m.usedEnd) {
            fs[0] = m.usedEnd;
            fl[0] = m.newCap - m.usedEnd;
            nf = 1;
        }
    }

    private void abortMove() {
        Move m = move;
        move = null;
        freeBelow = null;
        TerrainGl.bufDelete(m.newId);
        if (m.newSide != 0) {
            TerrainGl.bufDelete(m.newSide);
        }
        Terrain.STATS.compactAborts++;
    }

    void delete() {
        cancelGrowth();
        if (move != null) {
            abortMove();
        }
        if (id != 0) {
            TerrainGl.bufDelete(id);
            Terrain.STATS.capacityBytes -= (long) capUnits * unit;
            id = 0;
            epoch++;
        }
        if (side != 0) {
            TerrainGl.bufDelete(side);
            Terrain.STATS.capacityBytes -= (long) capUnits * sideUnit;
            side = 0;
        }
    }
}
