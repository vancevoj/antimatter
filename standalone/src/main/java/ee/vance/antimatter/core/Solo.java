package ee.vance.antimatter.core;

import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * Antimatter is the only mod (Antimatter Shaders may be installed next to it). Nobody else reads, hooks or replaces
 * what Antimatter changes then, so shortcuts that are a risk only in a modded game become the default. The player's own
 * choices always win, and installing another mod brings the normal defaults back at the next start.
 */
public final class Solo {
    public static final String KEY = "solo.mode";
    /** Part of the game or its loader, or Antimatter's own. */
    private static final Set<String> OWN = Set.of("minecraft", "java", "neoforge", "forge", "fml", "mcp", "javafml", "lowcodefml", "minecraftforge",
            "fabricloader", "mixinextras", "antimatter", "antimatter_shaders", "antimatter-shaders", "antimatter_benchmark", "antimatter-benchmark");
    /** Off by default next to other mods, on by default without them. World generation on all cores: other mods' surfaces, carvers and structures may not be made for it, the game's own are. */
    static final Set<Feature> EXTRA = EnumSet.of(Feature.CROWD, Feature.WORLDGEN_PARALLEL);

    private static boolean on, decided;
    private static List<String> others = List.of();

    private Solo() {
    }

    /** Called once, before the patches are chosen, with every installed mod id (null: unknown, treated as modded). */
    public static synchronized void decide(Collection<String> modIds) {
        TreeSet<String> found = new TreeSet<>();
        if (modIds == null) found.add("unknown");
        else for (String id : modIds) if (!OWN.contains(id) && !id.startsWith("fabric-")) found.add(id); // Fabric API is a library: alone it changes nothing
        others = List.copyOf(found);
        decided = true;
        Rivals.look(modIds);
        String mode = Config.string(KEY, "auto", "Run more aggressive when Antimatter is the only mod (Antimatter Shaders may be next to it): auto, off.").toLowerCase(java.util.Locale.ROOT);
        on = !Config.safeMode() && !"off".equals(mode) && found.isEmpty();
        Config.solo();
        if (!found.isEmpty()) ee.vance.antimatter.platform.Others.install();
        if (!alone()) Guard.disable(Feature.FRAME_LANE, "other mods expect that everything is drawn on the main thread");
        Log.info(on ? "Only mod: the more aggressive defaults are on" : "Only mod mode is off: " + ("off".equals(mode) ? "switched off" : Config.safeMode() ? "safe mode" : found.size() + " other mods"));
    }

    public static boolean on() {
        return on;
    }

    public static boolean extra(Feature f) {
        return EXTRA.contains(f);
    }

    /** No other mod is installed, whatever the setting says: hooks that a loader's library offers to mods stay unused. */
    public static boolean alone() {
        return decided && others.isEmpty();
    }
}
