package rip.antimatter.early;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
    /** Zoom: off, normal or scroll, and beside it, only while it is on, whether the camera is slow then. */
    public static final String ZOOM = "zoom.mode", ZOOM_CINEMATIC = "zoom.cinematic";
    /** Minecraft 26: its newer settings are there. */
    public static final boolean MODERN = false;

    private static final List<List<String>> HERE = of(MODERN, System.getProperty("os.name", "").toLowerCase(Locale.ROOT));

    private VideoPages() {
    }

    public static List<String> page(int page) {
        return HERE.get(page);
    }

    /** In a low window the first page needs the room of its headings. */
    public static boolean heading(int page, boolean low) {
        return !low || page != BASIC;
    }

    /** Whether a page has this setting. */
    public static boolean has(String key) {
        return HERE.stream().anyMatch(p -> p.contains(key));
    }

    static List<List<String>> of(boolean modern, String os) {
        List<String> display = new ArrayList<>(List.of("#" + VideoTabs.FRAME_RATE, "maxFps", "enableVsync"));
        if (modern) display.addAll(List.of("inactivityFpsLimit", "preferredGraphicsBackend"));
        display.add("#" + VideoTabs.SCREEN);
        if (modern) {
            display.add("exclusiveFullscreen");
            if (os.startsWith("windows")) display.add("preferDXGIPresent");
            if (os.startsWith("mac")) display.add("macFullscreenMenuVisibility");
        }
        display.addAll(List.of("resolution", "#" + VideoTabs.RESOLUTION, HardwareDefaults.SCALE_KEY, HardwareDefaults.FAST_KEY, HardwareDefaults.SHARPEN_KEY, HardwareDefaults.SMOOTH_KEY));

        List<String> graphics = new ArrayList<>(List.of("#" + VideoTabs.QUALITY));
        graphics.addAll(modern
                ? List.of("graphicsPreset", "-", "renderClouds", "cloudRange", "ao", "biomeBlendRadius", "entityShadows", "entityDistanceScaling", "cutoutLeaves", "mipmapLevels",
                        "textureFiltering", "maxAnisotropyBit", "improvedFog", "improvedTransparency")
                : List.of("graphicsMode", "renderClouds", "ao", "biomeBlendRadius", "entityShadows", "entityDistanceScaling", "terrain.farTerrain", "mipmapLevels"));
        graphics.addAll(List.of("#" + VideoTabs.LAND, "land.distance", "land.detail", "land.speed", "land.fog",
                "#" + VideoTabs.SHADER_PACKS, HardwareDefaults.SHADOW_KEY, HardwareDefaults.SHADOW_REUSE_KEY,
                "#" + VideoTabs.CULLING, "terrain.occlusion", "render.entityCull", "terrain.fogCull", "terrain.leafCull"));

        List<String> effects = new ArrayList<>(List.of("#" + VideoTabs.EFFECTS, "particles"));
        effects.addAll(modern ? List.of("weatherRadius", "bobView", "vignette") : List.of("bobView"));
        effects.addAll(List.of("fovEffectScale", "screenEffectScale", "glintStrength", "glintSpeed"));
        if (modern) effects.add("chunkSectionFadeInTime");
        effects.addAll(List.of("-", ZOOM, ZOOM_CINEMATIC));
        effects.addAll(List.of("#" + VideoTabs.MENUS, "theme.settings", "theme.game", Tint.KEY, LOADING, "ui.loadingFade", "inventory.blur", "inventory.dimming", "menuBackgroundBlurriness",
                "#" + VideoTabs.ON_SCREEN, "hud.corner", "hud.size", "attackIndicator", "showAutosaveIndicator", "cosmetics.tabStar", "ui.discord"));

        List<String> advanced = new ArrayList<>(List.of(BENCHMARK, "#" + VideoTabs.RENDERING, "prioritizeChunkUpdates"));
        if (!modern) advanced.add("frame.generation");
        advanced.addAll(List.of("#" + VideoTabs.FEATURES, GROUPS));

        return List.of(List.of("#" + VideoTabs.PRESETS, GOAL, "#" + VideoTabs.GENERAL, "renderDistance", "simulationDistance", "terrain.distantLand", "gamma",
                "fullscreen", "guiScale", SHOW_FPS, PACKS), List.copyOf(display), List.copyOf(graphics), List.copyOf(effects), List.copyOf(advanced));
    }

    /** What the settings of the first page are, for somebody who has never opened these settings. By key or by the game's name of it; null for all others. */
    public static String help(String key) {
        return switch (key) {
            case "renderDistance", "options.renderDistance" -> "How far you can see.";
            case "simulationDistance", "options.simulationDistance" -> "How far around you animals move and plants grow.";
            case "terrain.distantLand" -> "Shows land that is much farther away.";
            case "gamma", "options.gamma" -> "Makes caves and nights brighter.";
            case "fullscreen", "options.fullscreen" -> "Fills your whole screen with the game.";
            case "guiScale", "options.guiScale" -> "How big menus and text are.";
            case SHOW_FPS -> "Shows your FPS in a corner, or Stats with frame times, processor, graphics card and memory.";
            case PACKS -> "Makes light, water and shadows look better.";
            default -> null;
        };
    }

    /** What else a setting is found by in the search. */
    public static String words(String key) {
        return key + " " + switch (key) {
            case "maxFps" -> "fps frame rate limit";
            case "graphicsMode" -> "fast fancy fabulous leaf leaves";
            case "graphicsPreset" -> "fast fancy fabulous graphics quality";
            case "cutoutLeaves" -> "fast fancy leaves foliage";
            case "improvedTransparency" -> "fabulous graphics";
            case "preferredGraphicsBackend" -> "vulkan opengl renderer";
            case "terrain.distantLand" -> "distant land lod level of detail horizon far view distance";
            case "land.fog" -> "distant land fog haze mist horizon far view clear";
            case "land.distance", "land.detail", "land.speed" -> "distant land distance detail building lod level of detail horizon far view";
            case "render.scale" -> "render scale resolution upscale internal";
            case HardwareDefaults.SHARPEN_KEY -> "upscale sharpening render scale resolution sharpness sharpen cas";
            case HardwareDefaults.SMOOTH_KEY -> "anti aliasing antialiasing aa taa smooth edges jagged flicker shimmer snow";
            case HardwareDefaults.SHADOW_KEY -> "shadow quality shadow map resolution distance";
            case HardwareDefaults.FAST_KEY -> "shader upscaling fast rendering shader packs resolution upscale internal render scale";
            case HardwareDefaults.SHADOW_REUSE_KEY -> "shadow reuse shadow map cache update every frame shader packs";
            case "cosmetics.tabStar" -> "player list star tab names who uses antimatter";
            case "ui.discord" -> "discord status rich presence rpc activity";
            case ZOOM -> "zoom optifine scroll wheel magnify spyglass closer";
            case ZOOM_CINEMATIC -> "cinematic zoom smooth camera slow mouse";
            case "terrain.occlusion" -> "terrain culling";
            case "render.entityCull" -> "entity culling";
            case "terrain.fogCull" -> "fog culling";
            case "terrain.leafCull" -> "leaf culling leaves foliage fast leaves";
            case "terrain.farTerrain" -> "distant terrain " + HardwareDefaults.FAR_TERRAIN_MODE_KEY + " simplified full auto polygons plants caves";
            case "frame.generation" -> "frame generation experimental interpolation extrapolation";
            case SHOW_FPS -> "show fps overlay stats statistics performance frame rate counter";
            case "hud.corner" -> "overlay position corner";
            case "hud.size" -> "overlay size";
            case "theme.settings", "theme.game" -> "antimatter theme look style dark";
            case Tint.KEY -> "color colour hex code theme accent white red blue green purple pink look style";
            case "ui.loadingFade" -> "loading screen fade smooth resource pack server reload animation";
            case LOADING -> "loading screen mojang logo start reload picture";
            case "inventory.blur" -> "inventory blur";
            case "inventory.dimming" -> "inventory dimming opacity darkness background";
            case PACKS -> "shader packs shaders shaderpacks";
            case BENCHMARK -> "run benchmark fps test performance measure";
            default -> "";
        };
    }
}
