package rip.antimatter.mixin;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;

/**
 * Steps aside when another mod already owns a job. Generic rule: we never patch other mods,
 * we only stop doing the overlapping thing ourselves.
 */
final class Compat {
    private Compat() {
    }

    static void apply() {
        // Input thread mods deliver cursor events off the render thread with their own timing.
        if (present("ixeris")) {
            Guard.disable(Feature.MOUSE_RESAMPLE, "Ixeris owns input timing");
        }
        // It draws through no OpenGL of the game's: what we would draw goes nowhere.
        if (present("vulkanmod")) Guard.disable(Feature.DISTANT_LAND, "VulkanMod draws the world its own way");
        // They bend the cape too, or draw the player's clothes themselves.
        for (String id : new String[]{"waveycapes", "wavey_capes", "wavycapes", "physicsmod", "capephysics", "epicfight"}) {
            if (present(id)) Guard.disable(Feature.CAPE_PHYSICS, id + " moves capes itself");
        }
        // VMP replaces the whole biome lookup the rain cache listens in on.
        if (present("vmp")) {
            Guard.disable(Feature.WEATHER_CACHE, "VMP replaces the biome lookup");
        }
        // Recording and replay tools drive the timer themselves.
        if (present("replaymod") || present("flashback")) {
            Guard.disable(Feature.MSF_CLOCK, "a replay tool drives the timer");
        }
        // Singleplayer Jitter Fix holds the ticks of the client and the server together and sets the timer after each.
        if (present("smooth_animations")) {
            Guard.disable(Feature.MSF_CLOCK, "Singleplayer Jitter Fix sets the game's clock");
        }
        // Shader pack loaders own the whole frame and its targets.
        if (present("iris") || present("oculus")) {
            Guard.disable(Feature.PRESENT_DIRECT, "a shader loader owns the frame targets");
        }
        // ModernFix's optional identifier dedup (off by default) does the same job as mem.ids.
        if (present("modernfix") && modernFixOption("mixin.perf.deduplicate_location")) {
            Guard.disable(Feature.MEM_IDS, "ModernFix deduplicate_location is on");
        }
        // Renderers that replace vanilla's section uploads (they budget their own).
        if (present("sodium") || present("embeddium") || present("rubidium") || present("vulkanmod")) {
            Guard.disable(Feature.UPLOAD_BUDGET, "the installed renderer owns chunk uploads");
            // They ship their own model, pose, entity culling and animated texture paths.
            Guard.disable(Feature.MODEL_FAST, "the installed renderer has its own entity model path");
            Guard.disable(Feature.ENTITY_CULL, "the installed renderer culls entities by its own section graph");
            Guard.disable(Feature.ANIM_TEX, "the installed renderer tracks animated sprites itself");
            Guard.disable(Feature.QUAD_FAST, "the installed renderer has its own baked quad path");
            Guard.disable(Feature.PARTICLE_FAST, "the installed renderer has its own particle path");
            Guard.disable(Feature.JOIN_FIRST_VIEW, "the installed renderer schedules its own meshes");
            Guard.disable(Feature.SECTION_LISTS, "the installed renderer has its own section loops");
            Guard.disable(Feature.CHUNK_LAYER_BITS, "the installed renderer draws sections itself");
            Guard.disable(Feature.SECTION_PICK, "the installed renderer finds visible sections itself");
        }
        // Renderers with their own cloud pass, and shader loaders that draw clouds with their own programs.
        if (present("sodium") || present("embeddium") || present("rubidium") || present("iris") || present("oculus")
                || present("vulkanmod")) {
            Guard.disable(Feature.CLOUDS, "another renderer or a shader loader owns the clouds");
        }
        // Terrain renderers and shader loaders own the section draw path (Iris and Oculus also need one of them).
        if (present("sodium") || present("embeddium") || present("rubidium") || present("iris") || present("oculus")
                || present("nvidium") || present("vulkanmod")) {
            Guard.disable(Feature.TERRAIN, "another renderer owns terrain");
            Guard.disable(Feature.DIRTY_MESH, "another renderer owns terrain");
            // a shader pack's shadow pass draws terrain the camera does not see: nothing may sleep or be left unbuilt
            Guard.disable(Feature.TERRAIN_OLED, "another renderer owns terrain");
            Guard.disable(Feature.LEAF_CULL, "another renderer owns terrain"); // it has its own setting for leaves
        }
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
