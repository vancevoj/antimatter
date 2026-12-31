package ee.vance.antimatter.worldgen;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A table the game fills on first use, asked by several cores since the features of many chunks are placed at once. */
public final class SharedTable {
    private SharedTable() {
    }

    /** The same for any number of threads. A table that is no plain HashMap was already replaced by somebody (NeoForge, another mod) and stays. */
    public static <K, V> Map<K, V> of(Map<K, V> table) {
        return table != null && table.getClass() == HashMap.class ? new ConcurrentHashMap<>(table) : table;
    }
}
