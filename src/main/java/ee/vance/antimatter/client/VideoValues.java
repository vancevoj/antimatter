package ee.vance.antimatter.client;

import ee.vance.antimatter.api.PackLevels;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Live;
import ee.vance.antimatter.early.Goal;
import ee.vance.antimatter.early.HardwareDefaults;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.server.level.ParticleStatus;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** The settings a goal chooses ({@link Goals}), each by its name in options.txt or in Antimatter's file, with its value as text. */
final class VideoValues {
    /** 26.4.1: the game's Fancy is several settings. */
    static final boolean MODERN = true;

    record Value(Supplier<String> get, Consumer<String> set) {
    }

    private VideoValues() {
    }

    private static <T> void option(Map<String, Value> to, String key, OptionInstance<T> o, Function<String, T> of) {
        to.put(key, new Value(() -> String.valueOf(o.get()), v -> o.set(of.apply(v))));
    }

    static Map<String, Value> all(Minecraft mc) {
        Options o = mc.options;
        Map<String, Value> m = new LinkedHashMap<>();
        option(m, "renderDistance", o.renderDistance(), Integer::valueOf);
        option(m, "simulationDistance", o.simulationDistance(), Integer::valueOf);
        option(m, "cutoutLeaves", o.cutoutLeaves(), Boolean::valueOf);
        option(m, "improvedFog", o.improvedFog(), Boolean::valueOf);
        m.put("textureFiltering", new Value(() -> o.textureFiltering().get().name(), v -> o.textureFiltering().set(TextureFilteringMethod.valueOf(v))));
        option(m, "vignette", o.vignette(), Boolean::valueOf);
        option(m, "weatherRadius", o.weatherRadius(), Integer::valueOf);
        m.put("renderClouds", new Value(() -> o.cloudStatus().get().name(), v -> o.cloudStatus().set(CloudStatus.valueOf(v))));
        m.put("particles", new Value(() -> o.particles().get().name(), v -> o.particles().set(ParticleStatus.valueOf(v))));
        option(m, "entityDistanceScaling", o.entityDistanceScaling(), Double::valueOf);
        option(m, "biomeBlendRadius", o.biomeBlendRadius(), Integer::valueOf);
        option(m, "mipmapLevels", o.mipmapLevels(), Integer::valueOf);
        option(m, "entityShadows", o.entityShadows(), Boolean::valueOf);
        option(m, "maxFps", o.framerateLimit(), Integer::valueOf);
        option(m, "enableVsync", o.enableVsync(), Boolean::valueOf);
        own(m);
        return m;
    }

    /** Antimatter's own. */
    static void own(Map<String, Value> m) {
        m.put(HardwareDefaults.SCALE_KEY, new Value(() -> RenderScaleOption.current().id, v -> RenderScaleOption.apply(RenderScaleOption.Mode.of(v))));
        m.put(HardwareDefaults.SHADOW_KEY, new Value(() -> Config.shadowQualityMode, v -> {
            if (!Config.overridden(HardwareDefaults.SHADOW_KEY)) Config.shadowQualityMode = v;
            Config.set(HardwareDefaults.SHADOW_KEY, v);
        }));
        m.put(HardwareDefaults.FAST_KEY, new Value(() -> Config.fastRendering, FastRenderingOption::apply));
        m.put(HardwareDefaults.SHADOW_REUSE_KEY, new Value(() -> String.valueOf(Config.shadowReuse), v -> SettingsScreen.shadowReuse(Boolean.parseBoolean(v))));
        for (Feature f : new Feature[]{Feature.TERRAIN_SURFACE, Feature.LEAF_CULL, Feature.TERRAIN_FOG_CULL}) {
            m.put(f.id, new Value(() -> String.valueOf(Config.fileValue(f)), v -> Live.choose(java.util.List.of(f), Boolean.parseBoolean(v))));
        }
        var packs = PackLevels.source();
        if (packs != null) for (String p : packs.chosen().keySet()) m.put(Goal.PACK + p, new Value(() -> packs.chosen().getOrDefault(p, ""), v -> packs.choose(p, v)));
    }

    /** What Video Settings does itself after such a change. {@code before}: the values from before. */
    static void settle(Minecraft mc, Map<String, String> before) {
        Options o = mc.options;
        if (!String.valueOf(o.mipmapLevels().get()).equals(before.get("mipmapLevels")) || !o.textureFiltering().get().name().equals(before.get("textureFiltering"))) {
            textures(mc);
        }
        o.save();
    }

    /**
     * The textures follow the new values. While Minecraft's screen of the video settings is open there is nothing to do: when it
     * closes it compares with what it found and loads them again itself, and twice in a row would be one loading screen too many.
     */
    static void textures(Minecraft mc) {
        if (doesItself(mc.gui.screen())) return;
        mc.updateMaxMipLevel(mc.options.mipmapLevels().get());
        mc.delayTextureReload();
    }

    static boolean doesItself(net.minecraft.client.gui.screens.Screen open) {
        return open instanceof net.minecraft.client.gui.screens.options.VideoSettingsScreen;
    }

    /** The refresh rate of the monitor the window is on, 60 when nobody knows. */
    static int hz(Minecraft mc) {
        try {
            var monitor = mc.getWindow().findBestMonitor();
            int hz = monitor == null ? 0 : Math.round(monitor.currentMode().getRefreshRate());
            return hz > 0 ? hz : 60;
        } catch (RuntimeException e) {
            return 60;
        }
    }

    /** Video Settings again, with the new values on its sliders. */
    static void reopen(Minecraft mc, net.minecraft.client.gui.screens.Screen video) {
        mc.gui.setScreen(new net.minecraft.client.gui.screens.options.VideoSettingsScreen(ParentScreen.of(video), mc, mc.options));
    }

    /** Something else is on the screen than the world as it is played. */
    static boolean busy(Minecraft mc) {
        return mc.gui.screen() != null || mc.gui.overlay() != null || !mc.isWindowActive();
    }

    /** The game menu, which does not stop the game on a server. */
    static boolean menu(Minecraft mc) {
        return mc.gui.screen() instanceof net.minecraft.client.gui.screens.PauseScreen;
    }

    static boolean open(Minecraft mc) {
        return mc.gui.screen() instanceof net.minecraft.client.gui.screens.options.VideoSettingsScreen;
    }
}
