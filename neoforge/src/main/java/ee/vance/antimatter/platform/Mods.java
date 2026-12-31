package ee.vance.antimatter.platform;

import ee.vance.antimatter.neo.Loader;

import java.util.Set;
import java.util.stream.Collectors;

/** Which mods are installed, known before any game class loads. This one: NeoForge. */
public final class Mods {
    private Mods() {
    }

    /** Every mod id, or null when the loader cannot tell yet. */
    public static Set<String> ids() {
        try {
            var all = Loader.mods();
            return all == null ? null : all.stream().map(Loader.Mod::id).collect(Collectors.toUnmodifiableSet());
        } catch (Throwable t) {
            return null;
        }
    }
}
