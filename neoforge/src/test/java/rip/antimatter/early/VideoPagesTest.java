package rip.antimatter.early;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

class VideoPagesTest {
    /** Everything Video Settings had before it got a page for beginners, by version. */
    private static final List<String> BOTH = List.of("renderDistance", "simulationDistance", "terrain.distantLand", "land.distance", "land.detail", "land.speed", "land.fog", "maxFps", "enableVsync", "gamma",
            "fullscreen", "guiScale", "resolution", "renderClouds", "ao", "entityShadows", "particles", "entityDistanceScaling", "mipmapLevels", "biomeBlendRadius", "render.scale", HardwareDefaults.SHARPEN_KEY,
            HardwareDefaults.SHADOW_KEY, "terrain.occlusion", "render.entityCull", "terrain.fogCull", "terrain.leafCull", "bobView", "fovEffectScale", "screenEffectScale", "glintStrength", "glintSpeed",
            "menuBackgroundBlurriness", "inventory.blur", "inventory.dimming", "theme.settings", "theme.game", Tint.KEY, VideoPages.LOADING, "hud.fps", "hud.corner", "hud.size", "attackIndicator", "showAutosaveIndicator",
            "prioritizeChunkUpdates", HardwareDefaults.FAST_KEY, HardwareDefaults.SHADOW_REUSE_KEY, "cosmetics.tabStar", "ui.discord", "zoom.mode", "zoom.cinematic", "ui.loadingFade", HardwareDefaults.SMOOTH_KEY);
    private static final List<String> OLDER = List.of("graphicsMode", "terrain.farTerrain", "frame.generation");
    private static final List<String> NEWER = List.of("inactivityFpsLimit", "preferredGraphicsBackend", "exclusiveFullscreen", "graphicsPreset", "cloudRange", "weatherRadius", "cutoutLeaves", "improvedFog",
            "improvedTransparency", "textureFiltering", "maxAnisotropyBit", "vignette", "chunkSectionFadeInTime");

    private static List<String> settings(boolean modern, String os) {
        List<String> all = new ArrayList<>();
        for (var page : VideoPages.of(modern, os)) for (String key : page) if (!key.startsWith("#") && !key.equals("-")) all.add(key);
        return all;
    }

    @Test
    void noSettingIsLostAndNoneIsThereTwice() {
        for (boolean modern : new boolean[]{false, true}) for (String os : new String[]{"linux", "windows 11", "mac os x"}) {
            var now = settings(modern, os);
            assertEquals(now.size(), new TreeSet<>(now).size(), "twice: " + now);
            var before = new TreeSet<>(BOTH);
            before.addAll(modern ? NEWER : OLDER);
            if (modern && os.startsWith("windows")) before.add("preferDXGIPresent");
            if (modern && os.startsWith("mac")) before.add("macFullscreenMenuVisibility");
            before.addAll(List.of(VideoPages.GOAL, VideoPages.SHOW_FPS, VideoPages.PACKS, VideoPages.BENCHMARK, VideoPages.GROUPS));
            assertEquals(before, new TreeSet<>(now), os);
        }
    }

    @Test
    void theSimplestPageComesFirst() {
        assertEquals(List.of("Basic", "Display", "Graphics", "Effects & GUI", "Advanced"), VideoTabs.NAMES);
        assertEquals(310, VideoTabs.WIDTHS.stream().mapToInt(w -> w).sum() + VideoTabs.GAP, "the strip is as wide as the rows below it");
        for (boolean modern : new boolean[]{false, true}) {
            assertEquals(VideoTabs.NAMES.size(), VideoPages.of(modern, "linux").size());
            assertEquals(List.of("#Presets", VideoPages.GOAL, "#General", "renderDistance", "simulationDistance", "terrain.distantLand", "gamma", "fullscreen", "guiScale",
                    VideoPages.SHOW_FPS, VideoPages.PACKS), VideoPages.of(modern, "linux").get(VideoPages.BASIC));
            // Clouds belong to the graphics, particles to the effects.
            assertTrue(VideoPages.of(modern, "linux").get(VideoPages.GRAPHICS).contains("renderClouds"));
            assertTrue(VideoPages.of(modern, "linux").get(VideoPages.EFFECTS).contains("particles"));
            for (var page : VideoPages.of(modern, "linux")) assertTrue(page.getFirst().startsWith("#") || page.getFirst().equals(VideoPages.BENCHMARK), "a page begins with the name of what is on it");
        }
    }

    @Test
    void everySettingOfTheFirstPageIsExplainedInPlainWords() {
        for (String key : VideoPages.page(VideoPages.BASIC)) {
            if (key.startsWith("#")) continue;
            for (String help : key.equals(VideoPages.GOAL) ? List.of(Goal.FPS_HELP, Goal.DEFAULT_HELP, Goal.GRAPHICS_HELP) : java.util.Arrays.asList(VideoPages.help(key))) {
                assertNotNull(help, key);
                for (String word : List.of("chunk", "render scale", "VSync", "tick", "API", "simulation", "polygon")) assertFalse(help.contains(word), key + ": " + word);
            }
        }
        for (boolean modern : new boolean[]{false, true}) for (var page : VideoPages.of(modern, "linux")) for (String key : page) if (Goal.lockable(key)) assertNotEquals("resolution", key, "a lock needs a control of half a row");
        for (int i = VideoPages.DISPLAY; i <= VideoPages.ADVANCED; i++) for (String key : VideoPages.page(i)) assertNull(VideoPages.help(key), key);
    }

    @Test
    void theOldButtonIsStillFoundAsWhatItIsNow() {
        for (String s : List.of("defaults", "defaults for this device", "recommended", "restore", "preset")) assertTrue(Goal.matches(s), s);
        assertFalse(Goal.matches("shaders"));
    }
}
