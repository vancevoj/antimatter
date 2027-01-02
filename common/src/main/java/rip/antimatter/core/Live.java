package rip.antimatter.core;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Switches that work at once, in the middle of a game, because all of their code asks the switch each time. The patches of those on the
 * Graphics page are always put in, also when the switch is off at the start. The many others can be switched as long as they were on
 * at the start: one that was off then has no patches in the game, which is what somebody wants who looks for the cause of a problem.
 * Everything else is used while the game starts and waits for the next time (Config.stage).
 */
public final class Live {
    private static final Set<Feature> NOW = EnumSet.of(Feature.TERRAIN_OCCLUSION, Feature.TERRAIN_FOG_CULL, Feature.ENTITY_CULL, Feature.LEAF_CULL, Feature.DISTANT_LAND, Feature.CAPE_PHYSICS, Feature.TAB_STAR, Feature.DISCORD, Feature.LOADING_FADE,
            Feature.RENDER_SCALE, Feature.ANTI_ALIAS, Feature.TERRAIN_SURFACE);
    /** What has to happen after a change, for example land that is built once more. Set by the version's client part. Game thread. */
    public static volatile Consumer<Feature> after = f -> {
    };

    private Live() {
    }

    /** Features of these kinds ask their switch at every use (flipped by chance for minutes in both versions, see {@link #tick}). Not those that make something once and keep it. */
    private static final List<String> KINDS = List.of("animTex", "chunks", "entity", "frame", "gl", "gui", "hud", "join", "light", "mouse", "msf", "pacing", "particles", "render", "replay", "sim", "sound", "syncTrim", "terrain", "text", "tick",
            "ui", "world", "worldgen");
    private static final Set<String> ONCE = Set.of("terrain.waterSheets", "terrain.shrink", "terrain.builders", "terrain.stagedUploads", "terrain.uboOffsets", "terrain.drawId");

    private static boolean asks(Feature f) {
        int dot = f.id.indexOf('.');
        return (f.tier == Feature.Tier.T0 || f.tier == Feature.Tier.T1) && KINDS.contains(dot < 0 ? f.id : f.id.substring(0, dot)) && !ONCE.contains(f.id);
    }

    /** Its patches go in whatever the switch says (unless another mod or an error keeps the feature out). */
    public static boolean ready(Feature f) {
        return NOW.contains(f) && !Guard.blocked(f) && !Config.safeMode();
    }

    /** Whether a choice in the settings works now. */
    public static boolean now(Feature f) {
        return (ready(f) || asks(f) && !Guard.blocked(f) && !Config.safeMode()) && !Config.overridden(f.id) && f.canTurnOnNow();
    }

    /** Takes over what the player chose: at once where that is possible, else with the next start. */
    public static void choose(List<Feature> members, boolean on) {
        List<Feature> later = new ArrayList<>();
        for (Feature f : members) {
            if (!now(f)) {
                later.add(f);
                continue;
            }
            boolean was = f.on();
            Config.setFeature(f, on);
            if (was != f.on()) after.accept(f);
        }
        if (!later.isEmpty()) Config.stage(later, on);
    }

    /** Whether the player's choice waits for a restart. What only the start of the game uses has done its work already: nobody has to restart for that. */
    public static boolean waits(Feature f) {
        return now(f) ? Config.fileValue(f) != f.on() : !start(f) && Config.changed(f.id);
    }

    private static boolean start(Feature f) {
        return f.id.startsWith("boot.");
    }

    /** For the explanation of a setting. */
    public static String when(Feature f) {
        return now(f) ? "Works at once" : start(f) ? "Used at the next start" : "Restart to apply";
    }

    /** Every tick of the client. */
    public static void tick() {
    }
}
