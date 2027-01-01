package ee.vance.antimatter.memory;

import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Canonical strings for identifiers (ResourceLocation namespace and path).
 *
 * <p>Namespaces: one copy each, always (a mod count's worth of entries, capped so hostile network input cannot grow
 * it). The copy is the JVM's interned one, so it is also the same object as the string literals in mod code.
 * Paths: one copy each while loading (startup, world join, resource and data reloads), when nearly every long-lived
 * identifier is made. The table is dropped when the window closes, so identifiers made later (network, chat, per
 * frame lookups) cost nothing and nothing accumulates.
 */
public final class Ids {
    private static final int MAX_NAMESPACES = 8192;
    private static final int MAX_PATHS = 1_000_000;
    private static final ConcurrentHashMap<String, String> NAMESPACES = new ConcurrentHashMap<>();
    private static volatile ConcurrentHashMap<String, String> paths;

    static {
        LoadWindow.onAllClosed(() -> {
            synchronized (Ids.class) {
                paths = null;
            }
        });
    }

    private Ids() {
    }

    public static String namespace(String s) {
        String c = NAMESPACES.get(s);
        if (c != null) {
            return c;
        }
        if (NAMESPACES.size() >= MAX_NAMESPACES) {
            return s;
        }
        String canonical = s.intern();
        String prev = NAMESPACES.putIfAbsent(canonical, canonical);
        return prev != null ? prev : canonical;
    }

    public static String path(String s) {
        if (!LoadWindow.any()) {
            return s;
        }
        ConcurrentHashMap<String, String> m = paths;
        if (m == null) {
            synchronized (Ids.class) {
                m = paths;
                if (m == null) {
                    if (!LoadWindow.any()) {
                        return s;
                    }
                    paths = m = new ConcurrentHashMap<>(1 << 16);
                }
            }
        }
        String c = m.putIfAbsent(s, s);
        if (c != null) {
            return c;
        }
        if (m.size() > MAX_PATHS) {
            paths = null;
        }
        return s;
    }

    public static String line() {
        ConcurrentHashMap<String, String> m = paths;
        return String.format(Locale.ROOT, "Identifiers: %d namespaces shared, path table %s",
                NAMESPACES.size(), m == null ? "closed (loading over)" : "open, " + m.size() + " paths");
    }
}
