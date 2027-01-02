package rip.antimatter.land;

import java.util.concurrent.atomic.AtomicReferenceArray;

/** A small rolling square for one seed and dimension. Each worker owns its
 * generator. Only completed samples are published. A race may repeat an
 * adjacent calculation, but never waits for another worker or returns a
 * different coordinate's data. */
final class LandGrid<T> {
    private static final class Sample<T> {
        final int x, z;
        final T data;
        Sample(int x, int z, T data) {
            this.x = x;
            this.z = z;
            this.data = data;
        }
    }

    private final int side = Runtime.getRuntime().maxMemory() < (900L << 20) ? 32 : 64;
    private final AtomicReferenceArray<Sample<T>> cells = new AtomicReferenceArray<>(side * side);

    private int slot(int x, int z) {
        int mask = side - 1;
        return (z & mask) * side + (x & mask);
    }

    T get(int x, int z) {
        Sample<T> cell = cells.get(slot(x, z));
        return cell != null && cell.x == x && cell.z == z ? cell.data : null;
    }

    void put(int x, int z, T data) {
        cells.set(slot(x, z), new Sample<>(x, z, data));
    }
}
