package ee.vance.antimatter.platform;

import net.neoforged.fml.loading.LoadingModList;

import java.util.Set;
import java.util.stream.Collectors;

/** Which mods are installed, known before any game class loads (so apart from {@link Seam}). This one: NeoForge. */
public final class Mods {
    private Mods() {
    }

    /** Every mod id, or null when the loader cannot tell yet. */
    public static Set<String> ids() {
        try {
            var list = LoadingModList.get();
            return list == null ? null : list.getMods().stream().map(m -> m.getModId()).collect(Collectors.toUnmodifiableSet());
        } catch (Throwable t) {
            return null;
        }
    }
}
