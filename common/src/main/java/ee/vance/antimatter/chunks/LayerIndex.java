package ee.vance.antimatter.chunks;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.ToIntFunction;

/** One shared identity table for all sections. Only canonical objects with identity equality get a bit. */
final class LayerIndex {
    private final Object[] layers = new Object[Long.SIZE];
    private final AtomicLong seen = new AtomicLong();

    <T> LayerIndex(List<T> registered, ToIntFunction<T> ids) {
        long assigned = 0;
        for (T layer : registered) {
            int id = layer == null ? -1 : ids.applyAsInt(layer);
            if (id < 0 || id >= Long.SIZE) {
                continue;
            }
            long bit = 1L << id;
            if ((assigned & bit) != 0) {
                layers[id] = null;
                continue;
            }
            assigned |= bit;
            try {
                if (layer.getClass().getMethod("equals", Object.class).getDeclaringClass() == Object.class) {
                    layers[id] = layer;
                }
            } catch (ReflectiveOperationException | SecurityException ignored) {
                // Unproven equality keeps vanilla's membership scan.
            }
        }
    }

    long bit(Object layer, int id) {
        return id >= 0 && id < layers.length && layer != null && layers[id] == layer ? 1L << id : 0;
    }

    /** Call before publishing an addition. An unindexed element could compare equal to anything. */
    void record(long bit) {
        long added = bit == 0 ? -1L : bit;
        if ((seen.get() & added) != added) {
            seen.getAndUpdate(old -> old | added);
        }
    }

    boolean neverAdded(long bit) {
        return bit != 0 && (seen.get() & bit) == 0;
    }
}
