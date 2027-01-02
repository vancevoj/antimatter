package rip.antimatter.early;

import java.util.ArrayList;
import java.util.List;

/**
 * Which setting stands on which page of Video Settings, in the game and in the menu before it. A setting has one place only.
 * Keys are the names in options.txt, Antimatter's own ids, or one of the few words below. "#" begins a section, "-" a new row.
 */
public final class VideoPages {
    public static final int BASIC = 0, DISPLAY = 1, GRAPHICS = 2, EFFECTS = 3, ADVANCED = 4;
    /** The large buttons and the line below them, what the overlay shows, the list of shader packs, the benchmark, the groups of all features. */
    public static final String GOAL = "goal", SHOW_FPS = "hud.fps", PACKS = "packs", BENCHMARK = "benchmark", GROUPS = "groups";
    /** The picture while the game loads: antimatter or minecraft. */
    public static final String LOADING = "loading.screen";
    public static final String ZOOM = "zoom.mode", ZOOM_CINEMATIC = "zoom.cinematic";

    private static final List<List<String>> HERE = of();

    private VideoPages() {
    }

    public static List<String> page(int page) {
        return HERE.get(page);
    }

    /** Whether a page has this setting. */
    public static boolean has(String key) {
        return HERE.stream().anyMatch(p -> p.contains(key));
    }

    /** In a low window the first page needs the room of its headings. */
    public static boolean heading(int page, boolean low) {
        return !low || page != BASIC;
    }

    private static List<List<String>> of() {
        List<String> display = new ArrayList<>(Old.list("#" + VideoTabs.FRAME_RATE, "maxFps", "enableVsync", "#" + VideoTabs.SCREEN,
                "resolution", "#" + VideoTabs.RESOLUTION, HardwareDefaults.SCALE_KEY, HardwareDefaults.FAST_KEY, HardwareDefaults.SHARPEN_KEY));

        List<String> graphics = new ArrayList<>(Old.list("#" + VideoTabs.QUALITY, "graphicsMode", "renderClouds", "ao", "biomeBlendRadius", "entityShadows", "entityDistanceScaling", "terrain.farTerrain", "mipmapLevels",
                "advancedOpengl", "anaglyph", "anisotropicFiltering"));
        graphics.addAll(Old.list("#" + VideoTabs.LAND, "land.distance", "land.detail", "land.speed", "land.fog",
                "#" + VideoTabs.SHADER_PACKS, HardwareDefaults.SHADOW_KEY, HardwareDefaults.SHADOW_REUSE_KEY,
                "#" + VideoTabs.CULLING, "terrain.occlusion", "render.entityCull", "terrain.fogCull", "terrain.leafCull"));

        List<String> effects = new ArrayList<>(Old.list("#" + VideoTabs.EFFECTS, "particles", "bobView", "fovEffectScale", "screenEffectScale", "glintStrength", "glintSpeed", "-", ZOOM, ZOOM_CINEMATIC,
                "#" + VideoTabs.MENUS, "theme.settings", "theme.game", Tint.KEY, LOADING, "ui.loadingFade", "inventory.blur", "inventory.dimming", "menuBackgroundBlurriness",
                "#" + VideoTabs.ON_SCREEN, "hud.corner", "hud.size", "showAutosaveIndicator", "cosmetics.tabStar", "ui.discord"));

        List<String> advanced = new ArrayList<>(Old.list(BENCHMARK, "#" + VideoTabs.RENDERING, "prioritizeChunkUpdates", "frame.generation", "#" + VideoTabs.FEATURES, GROUPS));

        return Old.list(Old.list("#" + VideoTabs.PRESETS, GOAL, "#" + VideoTabs.GENERAL, "renderDistance", "terrain.distantLand", "gamma", "fullscreen", "guiScale", SHOW_FPS, PACKS),
                Old.copyList(display), Old.copyList(graphics), Old.copyList(effects), Old.copyList(advanced));
    }

    /** What the settings of the first page are, for somebody who has never opened these settings. By key or by the game's name of it; null for all others. */
    public static String help(String key) {
        switch (key) {
            case "renderDistance": case "options.renderDistance": return "How far you can see.";
            case "simulationDistance": case "options.simulationDistance": return "How far around you animals move and plants grow.";
            case "terrain.distantLand": return "Shows land that is much farther away.";
            case "gamma": case "options.gamma": return "Makes caves and nights brighter.";
            case "fullscreen": case "options.fullscreen": return "Fills your whole screen with the game.";
            case "guiScale": case "options.guiScale": return "How big menus and text are.";
            case SHOW_FPS: return "Shows your FPS in a corner, or Stats with frame times, processor, graphics card and memory.";
            case PACKS: return "Makes light, water and shadows look better.";
            default: return null;
        }
    }

    /** What else a setting is found by in the search. */
    public static String words(String key) {
        switch (key) {
            case "maxFps": return key + " " + "fps frame rate limit";
            case "graphicsMode": return key + " " + "fast fancy fabulous leaf leaves";
            case "graphicsPreset": return key + " " + "fast fancy fabulous graphics quality";
            case "cutoutLeaves": return key + " " + "fast fancy leaves foliage";
            case "improvedTransparency": return key + " " + "fabulous graphics";
            case "preferredGraphicsBackend": return key + " " + "vulkan opengl renderer";
            case "terrain.distantLand": return key + " " + "distant land lod level of detail horizon far view distance";
            case "land.distance": case "land.detail": case "land.speed": return key + " " + "distant land distance detail building lod level of detail horizon far view";
            case "land.fog": return key + " " + "distant land fog haze mist horizon far view clear";
            case ZOOM: return key + " " + "zoom optifine scroll wheel magnify spyglass closer";
            case ZOOM_CINEMATIC: return key + " " + "cinematic zoom smooth camera slow mouse";
            case "render.scale": return key + " " + "render scale resolution upscale internal";
            case HardwareDefaults.SHARPEN_KEY: return key + " " + "upscale sharpening render scale resolution sharpness sharpen cas";
            case HardwareDefaults.SHADOW_KEY: return key + " " + "shadow quality shadow map resolution distance";
            case HardwareDefaults.FAST_KEY: return key + " " + "shader upscaling fast rendering shader packs resolution upscale internal render scale";
            case HardwareDefaults.SHADOW_REUSE_KEY: return key + " " + "shadow reuse shadow map cache update every frame shader packs";
            case "ui.discord": return key + " " + "discord status rich presence rpc activity";
            case "cosmetics.tabStar": return key + " " + "player list star tab names who uses antimatter";
            case "terrain.occlusion": return key + " " + "terrain culling";
            case "render.entityCull": return key + " " + "entity culling";
            case "terrain.fogCull": return key + " " + "fog culling";
            case "terrain.leafCull": return key + " " + "leaf culling leaves foliage fast leaves";
            case "terrain.farTerrain":
                return key + " " + "distant terrain " + HardwareDefaults.FAR_TERRAIN_MODE_KEY + " simplified full auto polygons plants caves";
            case "frame.generation": return key + " " + "frame generation experimental interpolation extrapolation";
            case SHOW_FPS: return key + " " + "show fps overlay stats statistics performance frame rate counter";
            case "hud.corner": return key + " " + "overlay position corner";
            case "hud.size": return key + " " + "overlay size";
            case Tint.KEY: return key + " " + "color colour hex code theme accent white red blue green purple pink look style";
            case "theme.settings": case "theme.game": return key + " " + "antimatter theme look style dark";
            case "ui.loadingFade": return key + " " + "loading screen fade smooth resource pack server reload animation";
            case LOADING: return key + " " + "loading screen mojang logo start reload picture";
            case "inventory.blur": return key + " " + "inventory blur";
            case "inventory.dimming": return key + " " + "inventory dimming opacity darkness background";
            case PACKS: return key + " " + "shader packs shaders shaderpacks";
            case BENCHMARK: return key + " " + "run benchmark fps test performance measure";
            default: return key + " " + "";
        }
    }
}
