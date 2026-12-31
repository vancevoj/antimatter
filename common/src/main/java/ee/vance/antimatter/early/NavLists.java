package ee.vance.antimatter.early;

import ee.vance.antimatter.early.NavOptions.Cycle;
import ee.vance.antimatter.early.NavOptions.IntSlide;
import ee.vance.antimatter.early.NavOptions.Label;
import ee.vance.antimatter.early.NavOptions.Opt;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static ee.vance.antimatter.early.NavOptions.bool;
import static ee.vance.antimatter.early.NavOptions.d;
import static ee.vance.antimatter.early.NavOptions.generic;
import static ee.vance.antimatter.early.NavOptions.names;

/** What the options screens of 26.4.1 show, where it is not what 1.21.1 has. Names, ranges and texts as the game writes them. */
final class NavLists {
    private NavLists() {
    }

    /** A choice the game stores as a word in quotes. */
    private static Cycle word(String key, String caption, String def, String[] values, String... names) {
        Cycle c = new Cycle(key, caption, "\"" + def + "\"", values, names(names));
        c.quoted = true;
        return c;
    }

    private static Label number(String text) {
        return (t, c, o, v) -> generic(t, c, t.fmt(text, (int) d(v)));
    }

    static List<Opt> video(int maxScale) {
        List<Opt> l = new ArrayList<>(NavOptions.video(maxScale));
        l.removeIf(o -> o.key.equals("graphicsMode") || o.key.equals("renderClouds"));
        l.add(word("renderClouds", "options.renderClouds", "true", new String[]{"false", "fast", "true"}, "options.off", "options.clouds.fast", "options.clouds.fancy"));
        String[] presets = {"fast", "fancy", "fabulous", "custom"};
        l.add(new IntSlide("graphicsPreset", "options.graphics.preset", "\"fancy\"", 0, 3, (t, c, o, v) -> generic(t, c, t.tr("options.graphics." + v))) {
            @Override
            int raw(String stored) {
                return Math.max(0, List.of(presets).indexOf(stored));
            }

            @Override
            String fromSlider(double s) {
                return "\"" + presets[Integer.parseInt(super.fromSlider(s))] + "\"";
            }
        });
        l.add(word("inactivityFpsLimit", "options.inactivityFpsLimit", "afk", new String[]{"minimized", "afk"}, "options.inactivityFpsLimit.minimized", "options.inactivityFpsLimit.afk"));
        l.add(word("preferredGraphicsBackend", "options.graphicsApi", "default", new String[]{"default", "opengl", "vulkan"}, "options.graphicsApi.default", "options.graphicsApi.opengl", "options.graphicsApi.vulkanNonExperimental"));
        l.add(bool("exclusiveFullscreen", "options.exclusiveFullscreen", false));
        l.add(bool("preferDXGIPresent", "options.preferDXGIPresent.experimental", false));
        l.add(new IntSlide("cloudRange", "options.renderCloudsDistance", "128", 2, 128, number("options.chunks")));
        l.add(new IntSlide("weatherRadius", "options.weatherRadius", "10", 3, 10, number("options.blocks")));
        l.add(bool("cutoutLeaves", "options.cutoutLeaves", true));
        l.add(bool("improvedFog", "options.improvedFog", true));
        l.add(bool("improvedTransparency", "options.improvedTransparency", false));
        l.add(NavOptions.ids("textureFiltering", "options.textureFiltering", 0, "options.textureFiltering.none", "options.textureFiltering.rgss", "options.textureFiltering.anisotropic"));
        l.add(new IntSlide("maxAnisotropyBit", "options.maxAnisotropy", "2", 1, 3, (t, c, o, v) -> generic(t, c, t.fmt("options.multiplier", 1 << (int) d(v)))));
        l.add(bool("vignette", "options.vignette", true));
        l.add(new IntSlide("chunkSectionFadeInTime", "options.chunkFade", "0.75", 0, 40, 1, 20, true,
                (t, c, o, v) -> d(v) <= 0 ? t.fmt("options.chunkFade.none") : t.fmt("options.chunkFade.seconds", String.format(Locale.ROOT, "%.2f", d(v)))));
        return l;
    }

    /** The options a graphics preset sets, for Fast, Fancy and Fabulous. */
    private static final String[][] PRESET = {
            {"biomeBlendRadius", "1", "2", "2"}, {"renderDistance", "8", "16", "32"}, {"prioritizeChunkUpdates", "0", "1", "1"}, {"simulationDistance", "6", "12", "12"},
            {"ao", "false", "true", "true"}, {"renderClouds", "\"fast\"", "\"true\"", "\"true\""}, {"particles", "1", "0", "0"}, {"mipmapLevels", "2", "4", "4"},
            {"entityShadows", "false", "true", "true"}, {"entityDistanceScaling", "0.75", "1.0", "1.25"}, {"menuBackgroundBlurriness", "2", "5", "5"}, {"cloudRange", "32", "64", "128"},
            {"cutoutLeaves", "false", "true", "true"}, {"improvedFog", "false", "true", "true"}, {"improvedTransparency", "false", "false", "true"}, {"weatherRadius", "5", "10", "10"},
            {"maxAnisotropyBit", "1", "1", "2"}, {"textureFiltering", "0", "1", "2"}};
    private static boolean presetting;

    /** After a change: a preset sets its options, and any of them changed by hand makes the preset Custom. */
    static void changed(NavOptions o, String key, String value) {
        Instant.optionChanged(key, value);
        if (presetting) return;
        presetting = true;
        try {
            int column = List.of("\"fast\"", "\"fancy\"", "\"fabulous\"").indexOf(value) + 1;
            for (String[] p : PRESET) {
                if (!key.equals("graphicsPreset")) {
                    if (p[0].equals(key)) o.set("graphicsPreset", "\"custom\"");
                } else if (column > 0) o.set(p[0], p[0].equals("renderDistance") ? String.valueOf(Math.min(Integer.parseInt(p[column]), NavOptions.maxDistance())) : p[column]);
            }
        } finally {
            presetting = false;
        }
    }

    static List<Opt> controls() {
        Label hold = (t, c, o, v) -> generic(t, c, t.tr("true".equals(v) ? "options.key.toggle" : "options.key.hold"));
        List<Opt> l = new ArrayList<>();
        for (String[] k : new String[][]{{"toggleCrouch", "key.sneak"}, {"toggleSprint", "key.sprint"}, {"toggleAttack", "key.attack"}, {"toggleUse", "key.use"}})
            l.add(new Cycle(k[0], k[1], "false", new String[]{"false", "true"}, hold));
        l.add(bool("autoJump", "options.autoJump", false));
        l.add(new IntSlide("sprintWindow", "options.sprintWindow", "7", 0, 10, (t, c, o, v) -> generic(t, c, d(v) == 0 ? t.tr("options.off") : t.fmt("options.value", (int) d(v)))));
        l.add(bool("quitShortcuts", "options.quitShortcuts", true));
        if (System.getProperty("os.name", "").startsWith("Mac")) l.add(bool("ctrlClickEmulatesRightClick", "options.ctrlClickEmulatesRightClick", false));
        l.add(bool("operatorItemsTab", "options.operatorItemsTab", false));
        return l;
    }

    static List<Opt> mouse() {
        Map<String, Opt> m = new HashMap<>();
        for (Opt o : NavOptions.mouse(false)) m.put(o.key, o);
        return List.of(m.get("mouseSensitivity"), m.get("mouseWheelSensitivity"), m.get("discrete_mouse_scroll"), bool("invertXMouse", "options.invertMouseX", false),
                bool("invertYMouse", "options.invertMouseY", false), bool("allowCursorChanges", "options.allowCursorChanges", true));
    }

    static List<Opt> sound() {
        List<Opt> l = new ArrayList<>(NavOptions.soundButtons());
        l.add(word("musicFrequency", "options.music_frequency", "DEFAULT", new String[]{"DEFAULT", "FREQUENT", "CONSTANT"}, "options.music_frequency.default", "options.music_frequency.frequent", "options.music_frequency.constant"));
        l.add(word("musicToast", "options.musicToast", "never", new String[]{"never", "pause", "pause_and_toast"}, "options.musicToast.never", "options.musicToast.pauseMenu", "options.musicToast.pauseMenuAndToast"));
        return l;
    }

    static List<Opt> chat() {
        List<Opt> l = new ArrayList<>(NavOptions.chat());
        l.add(bool("saveChatDrafts", "options.chat.drafts", false));
        return l;
    }

    static List<Opt> accessibility() {
        List<Opt> l = new ArrayList<>(NavOptions.accessibility());
        l.removeIf(o -> o.key.equals("autoJump") || o.key.startsWith("toggle"));
        l.add(bool("rotateWithMinecart", "options.rotateWithMinecart", false));
        l.add(bool("highContrastBlockOutline", "options.accessibility.high_contrast_block_outline", false));
        return l;
    }
}
