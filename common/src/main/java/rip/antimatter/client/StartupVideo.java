package rip.antimatter.client;

import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.early.VideoPages;
import rip.antimatter.early.VideoTabs;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.hud.FpsOverlay;
import net.minecraft.client.gui.screens.Screen;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Apply explicit edits only, after the real renderer and all options are ready. */
public final class StartupVideo {
    private StartupVideo() {}

    public static void apply(Map<String, String> changes) {
        if (changes.isEmpty()) return;
        // Older early menus queued this key; the early menu now chooses High FPS (Goals.early).
        if (changes.containsKey(HardwareDefaults.RESET_KEY)) Config.restoreRecommended();
        for (Feature f : List.of(Feature.DH_LIGHTING, Feature.DH_BLEND)) {
            String v = changes.get(f.id);
            if (v != null && !Config.safeMode() && !Config.overridden(f.id)) Config.setFeature(f, Boolean.parseBoolean(v));
        }
        for (boolean state : new boolean[]{false, true}) {
            List<Feature> switches = Arrays.stream(Feature.values())
                    .filter(f -> f != Feature.DH_LIGHTING && f != Feature.DH_BLEND)
                    .filter(f -> f != Feature.FRAMEGEN && f != Feature.RENDER_SCALE && f != Feature.FAR_TERRAIN)
                    .filter(f -> Boolean.toString(state).equals(changes.get(f.id))
                            && (HardwareDefaults.KEYS.contains(f.id) || Config.fileValue(f) != state)).toList();
            if (!switches.isEmpty()) rip.antimatter.core.Live.choose(switches, state);
        }
        // The goal was applied before all of this (Goals.early): what was changed beside it stays the player's.
        changes.forEach((key, value) -> {
            switch (key) {
                case HardwareDefaults.SCALE_KEY -> RenderScaleOption.apply(!Boolean.parseBoolean(value)
                        ? RenderScaleOption.Mode.OFF
                        : RenderScaleOption.Mode.of(changes.getOrDefault(HardwareDefaults.SCALE_MODE_KEY, "auto")));
                case HardwareDefaults.SHARPEN_KEY -> SharpenOption.apply(SharpenOption.Mode.of(value));
                case HardwareDefaults.FAST_KEY -> FastRenderingOption.apply(value);
                case HardwareDefaults.SHADOW_KEY -> ShadowQualityOption.apply(ShadowQualityOption.Mode.of(value));
                case "hud.fps" -> FpsOverlay.option().set(switch (value) {
                    case "fps" -> FpsOverlay.Mode.FPS;
                    case "performance" -> FpsOverlay.Mode.PERFORMANCE;
                    default -> FpsOverlay.Mode.OFF;
                });
                case "hud.size" -> Config.set(key, Config.hudSize = value);
                case "land.distance" -> Config.set(key, String.valueOf(Config.landDistance = Integer.parseInt(value)));
                case "land.detail" -> Config.set(key, Config.landDetail = value);
                case "land.speed" -> Config.set(key, Config.landSpeed = value);
                case "land.fog" -> Config.set(key, String.valueOf(Config.landFog = Integer.parseInt(value)));
                case "theme.settings" -> Config.set(key, String.valueOf(Config.themeSettings = Boolean.parseBoolean(value)));
                case "theme.game" -> Config.set(key, String.valueOf(Config.themeGame = Boolean.parseBoolean(value)));
                case rip.antimatter.early.Tint.KEY -> ColorWidget.choose(rip.antimatter.early.Tint.of(value));
                case VideoPages.LOADING -> Config.setLoadingScreen(!value.equals("minecraft"));
                case Config.INVENTORY_DIMMING_KEY -> Config.setInventoryDimming(Integer.parseInt(value));
                case "inventory.blur" -> Config.setInventoryBlur(Integer.parseInt(value));
            }
        });
        if (changes.containsKey("hud.corner")) {
            if (Config.hudFps.equals("left") || Config.hudFps.equals("right")) Config.set("hud.fps", Config.hudFps = "fps");
            Config.set("hud.corner", Config.hudCorner = changes.get("hud.corner"));
        }
    }

    public static void restore(Screen screen, VideoTabs.View view, String tuning) {
        if (view == null) return;
        for (var child : screen.children()) {
            if (child instanceof VideoList list) {
                list.restore(view);
                return;
            }
        }
    }
}
