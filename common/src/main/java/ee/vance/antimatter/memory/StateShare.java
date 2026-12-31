package ee.vance.antimatter.memory;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Equal insides of block state data, shared while loading.
 *
 * <ul>
 * <li>Every state's property map (a Reference2ObjectArrayMap) holds a key array and a value array. All states of a
 * definition have the same key array content, and blocks of one kind (all stairs, all slabs) have the same value
 * tuples, so 400 k states hold a few thousand distinct arrays. The map objects keep their identity; only the arrays
 * are shared. Vanilla never writes to a state's map after the definition is built (neighbour maps are copies).</li>
 * <li>Every state's cache holds a face sturdiness array (18 booleans) and an occlusion shape array (6 shapes), with
 * a handful of distinct contents. They are written only inside the cache's constructor.</li>
 * </ul>
 * Arrays compare by content (references by identity), so a shared array is equal element for element to the one it
 * replaces. The tables exist only inside load windows (startup, reloads, world join, when states and caches are made).
 */
public final class StateShare {
    private static final AtomicLong FACES = new AtomicLong(), FACES_SHARED = new AtomicLong();
    private static final AtomicLong CACHES = new AtomicLong(), CACHES_SHARED = new AtomicLong();
    private static final AtomicLong SHARED = new AtomicLong(), SEEN = new AtomicLong(), BYTES = new AtomicLong();

    static {
        LoadWindow.onAllClosed(StateShare::drop);
    }

    private StateShare() {
    }

    private static synchronized void drop() {
    }

    public static String line() {
        return String.format(Locale.ROOT, "State data: %d of %d arrays shared, %d of %d state caches shared, %d of %d occlusion face slices shared (%.1f MB in arrays and caches)",
                SHARED.get(), SEEN.get(), CACHES_SHARED.get(), CACHES.get(), FACES_SHARED.get(), FACES.get(), BYTES.get() / 1e6);
    }
}
