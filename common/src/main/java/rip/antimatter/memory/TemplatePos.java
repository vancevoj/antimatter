package rip.antimatter.memory;

import net.minecraft.util.math.BlockPos;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * One BlockPos per position inside structure templates.
 *
 * <p>Every block of a loaded structure template holds its own BlockPos (template relative, small coordinates): 1.5 M
 * of them on the pack in a world, 24 bytes each, but only a few hundred thousand distinct positions. BlockPos is
 * immutable (only its MutableBlockPos subclass writes the coordinates) and compared by value; vanilla already shares
 * instances (BlockPos.ZERO, offset by zero and immutable() return the same object). Only exact BlockPos instances are
 * replaced, by one with the same coordinates.
 */
public final class TemplatePos {
    private static final int SIDE = 64;
    private static final int MAX_OTHER = 1 << 16;
    private static volatile AtomicReferenceArray<BlockPos> grid;
    private static final ConcurrentHashMap<Long, BlockPos> OTHER = new ConcurrentHashMap<>();
    private static final AtomicLong SHARED = new AtomicLong(), MADE = new AtomicLong();

    private TemplatePos() {
    }

    public static BlockPos of(BlockPos p) {
        if (p == null || p.getClass() != BlockPos.class) {
            return p;
        }
        int x = p.getX(), y = p.getY(), z = p.getZ();
        BlockPos c;
        if ((x | y | z) >= 0 && x < SIDE && y < SIDE && z < SIDE) {
            AtomicReferenceArray<BlockPos> g = grid;
            if (g == null) {
                synchronized (TemplatePos.class) {
                    g = grid;
                    if (g == null) {
                        grid = g = new AtomicReferenceArray<>(SIDE * SIDE * SIDE);
                    }
                }
            }
            int i = (y * SIDE + z) * SIDE + x;
            c = g.get(i);
            if (c == null) {
                // the array publishes safely (BlockPos's coordinate fields are not final)
                BlockPos w = g.compareAndSet(i, null, p) ? null : g.get(i);
                if (w == null) {
                    MADE.incrementAndGet();
                    return p;
                }
                c = w;
            }
        } else {
            long k = p.toLong();
            c = OTHER.get(k);
            if (c == null) {
                if (OTHER.size() >= MAX_OTHER) {
                    return p;
                }
                c = OTHER.putIfAbsent(k, p);
                if (c == null) {
                    MADE.incrementAndGet();
                    return p;
                }
            }
        }
        if (!p.equals(c)) return p;
        SHARED.incrementAndGet();
        return c;
    }

    public static String line() {
        return String.format(Locale.ROOT, "Structure template positions: %d shared, %d distinct", SHARED.get(), MADE.get());
    }
}
