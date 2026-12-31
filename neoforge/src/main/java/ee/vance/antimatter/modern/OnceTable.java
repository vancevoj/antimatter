package ee.vance.antimatter.modern;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * In front of a table that is made for one thread: any number of cores look things up here without a lock, and only for a
 * new key one of them at a time asks the table behind.
 */
public final class OnceTable<K, V> {
    private final ConcurrentHashMap<K, V> known = new ConcurrentHashMap<>();

    /** {@code behind} never returns null. */
    public V get(K key, Function<K, V> behind) {
        V v = known.get(key);
        if (v != null) return v;
        synchronized (known) {
            v = known.get(key);
            if (v == null) known.put(key, v = behind.apply(key));
            return v;
        }
    }
}
