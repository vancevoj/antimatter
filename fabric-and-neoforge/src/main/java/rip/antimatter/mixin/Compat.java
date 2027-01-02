package rip.antimatter.mixin;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;

/**
 * Steps aside when another mod already owns a job, for what cannot be seen from its patches ({@code platform/Beside}
 * compares those by itself). We never change other mods, we only stop doing the overlapping thing ourselves.
 * This version's own list: here a renderer like Sodium draws the land, everything else is still the game's work, so
 * faster models and particles stay on next to it.
 */
final class Compat {
    private Compat() {
    }

    static void apply() {
        // Input thread mods deliver cursor events off the render thread with their own timing.
        if (present("ixeris")) Guard.disable(Feature.MOUSE_RESAMPLE, "Ixeris owns input timing");
        // They bend the cape too, or draw the player's clothes themselves.
        for (String id : new String[]{"waveycapes", "wavey_capes", "wavycapes", "physicsmod", "capephysics", "epicfight"}) {
            if (present(id)) Guard.disable(Feature.CAPE_PHYSICS, id + " moves capes itself");
        }
        // Recording and replay tools drive the timer themselves.
        if (present("replaymod") || present("flashback")) Guard.disable(Feature.MSF_CLOCK, "a replay tool drives the timer");
        // ModernFix's optional identifier dedup (off by default) does the same job as mem.ids.
        if (present("modernfix") && modernFixOption("mixin.perf.deduplicate_location")) Guard.disable(Feature.MEM_IDS, "ModernFix deduplicate_location is on");
        String renderer = first("sodium", "embeddium", "vulkanmod", "nvidium"), shaders = first("iris", "oculus");
        if (renderer != null) {
            // They build and draw the sections of the land themselves, so what we would learn while building sections is missing.
            Guard.disable(Feature.UPLOAD_BUDGET, renderer + " uploads the land itself");
            Guard.disable(Feature.ENTITY_CULL, renderer + " knows which sections are seen, we do not");
            Guard.disable(Feature.ANIM_TEX, renderer + " keeps track of moving textures itself");
            Guard.disable(Feature.QUAD_FAST, renderer + " builds the land itself");
            Guard.disable(Feature.JOIN_FIRST_VIEW, renderer + " builds the land itself");
            Guard.disable(Feature.SECTION_LISTS, renderer + " has its own lists of sections");
            Guard.disable(Feature.CHUNK_LAYER_BITS, renderer + " draws the sections itself");
            Guard.disable(Feature.SECTION_PICK, renderer + " finds the visible sections itself");
        }
        if (renderer != null || shaders != null) {
            String who = renderer != null ? renderer : shaders;
            Guard.disable(Feature.TERRAIN, who + " draws the land");
            Guard.disable(Feature.DIRTY_MESH, who + " draws the land");
            // a shader pack's shadow pass draws land the camera does not see: nothing may sleep or be left unbuilt
            Guard.disable(Feature.TERRAIN_OLED, who + " draws the land");
            Guard.disable(Feature.LEAF_CULL, who + " draws the land"); // it has its own setting for leaves
            Guard.disable(Feature.CLOUDS, who + " draws the clouds");
        }
        if (shaders != null) Guard.disable(Feature.PRESENT_DIRECT, shaders + " owns the picture");
        if (portals()) {
            // For every portal in view the world is drawn once more within the frame, from another place and often of another
            // dimension: what counts on one view in a frame, or on one world, leaves the drawing to the game.
            for (Feature f : new Feature[]{Feature.TERRAIN, Feature.DIRTY_MESH, Feature.TERRAIN_OLED, Feature.UPLOAD_BUDGET, Feature.ENTITY_CULL, Feature.SECTION_LISTS,
                    Feature.SECTION_PICK, Feature.WHOLE_VIEW, Feature.CHUNK_LAYER_BITS, Feature.JOIN_FIRST_VIEW, Feature.CLOUDS, Feature.PRESENT_DIRECT, Feature.RENDER_SCALE,
                    Feature.FRAME_GARBAGE, Feature.WINDOW_CLEAR, Feature.WEATHER_CACHE, Feature.SKY_COLOR, Feature.DISTANT_LAND, Feature.FRAMEGEN, Feature.CROWD}) {
                Guard.disable(f, "a portal mod draws the world several times in a frame");
            }
        }
    }

    /** Immersive Portals and BrokenPortals: portals one looks and walks through. */
    static boolean portals() {
        return present("immersive_portals") || present("immersive_portals_core") || present("imm_ptl") || present("brokenportals");
    }

    private static String first(String... ids) {
        for (String id : ids) if (present(id)) return id;
        return null;
    }

    /** A ModernFix mixin option the player set to true in config/modernfix-mixins.properties. */
    static boolean modernFixOption(String key) {
        try {
            java.util.Properties p = new java.util.Properties();
            try (var in = java.nio.file.Files.newBufferedReader(AntimatterMixinPlugin.configDir().resolve("modernfix-mixins.properties"))) {
                p.load(in);
            }
            return Boolean.parseBoolean(p.getProperty(key, "false").trim());
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean present(String modId) {
        try {
            var ids = rip.antimatter.platform.Mods.ids();
            return ids != null && ids.contains(modId);
        } catch (Throwable t) {
            return false;
        }
    }
}
