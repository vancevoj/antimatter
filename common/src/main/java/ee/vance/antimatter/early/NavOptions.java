package ee.vance.antimatter.early;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.DoubleUnaryOperator;

/**
 * options.txt for the early menus: read once, every change written back at once in the game's own format (same keys,
 * same value text as {@code Options.save}, every other line untouched), and remembered so the game can apply it at the
 * hand-over through its own option objects ({@code OptionInstance.set}, the same path as a change made in game).
 * Option definitions mirror the game's: key, caption, range, default, slider mapping and label.
 */
final class NavOptions {
    final Path file;
    private final List<String> lines = new ArrayList<>();
    private final Map<String, String> values = new LinkedHashMap<>();
    /** Keys changed in the early menus, with their new value text, in the order changed. */
    final Map<String, String> changed = new LinkedHashMap<>();
    /**
     * False when the game has no options.txt yet: the early menus never create it. The Default Options mod copies a
     * pack's options.txt (its resource packs among them) only while there is none, so a file written here first would
     * cost the pack its defaults for good. The changes are applied at the hand-over anyway.
     */
    private boolean writeBack = true;

    private NavOptions(Path file) {
        this.file = file;
    }

    static NavOptions load(Path gameDir) {
        NavOptions o = new NavOptions(gameDir.resolve("options.txt"));
        Path src = o.file;
        if (!Files.isRegularFile(src)) {
            o.writeBack = false;
            // What the game will read: the pack's Default Options copy, as the early title does (Instant.readOptions).
            src = gameDir.resolve("config").resolve("defaultoptions").resolve("options.txt");
        }
        try {
            if (Files.isRegularFile(src)) {
                for (String l : Files.readAllLines(src, StandardCharsets.UTF_8)) {
                    o.lines.add(l);
                    int i = l.indexOf(':');
                    if (i > 0) {
                        o.values.put(l.substring(0, i), l.substring(i + 1));
                    }
                }
            }
        } catch (IOException ignored) {
            // defaults
        }
        return o;
    }

    synchronized String get(String key, String def) {
        return values.getOrDefault(key, def);
    }

    synchronized Map<String, String> snapshot() {
        return new LinkedHashMap<>(values);
    }

    synchronized void set(String key, String value) {
        if (value.equals(values.get(key))) {
            return;
        }
        changed.put(key, value);
        put(key, value);
        Instant.optionChanged(key, value);
        save(key);
    }

    /**
     * An option that is applied at once, not at the hand-over (full screen): what it is by now. write: the game has not
     * read the file yet and shall find it there.
     */
    synchronized void follow(String key, String value, boolean write) {
        changed.remove(key);
        if (value.equals(values.getOrDefault(key, "false"))) {
            return;
        }
        put(key, value);
        if (write) {
            save(key);
        }
    }

    private void put(String key, String value) {
        values.put(key, value);
        boolean found = false;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (l.startsWith(key + ":")) {
                lines.set(i, key + ":" + value);
                found = true;
                break;
            }
        }
        if (!found) {
            lines.add(key + ":" + value);
        }
    }

    private void save(String key) {
        if (!writeBack) {
            return;
        }
        try {
            Path tmp = file.resolveSibling("options.txt.antimatter-tmp");
            Files.write(tmp, lines, StandardCharsets.UTF_8);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {
            // applied at the hand-over anyway
        }
    }

    synchronized Map<String, String> changes() {
        return new LinkedHashMap<>(changed);
    }

    // ---------------------------------------------------------------- definitions

    interface Label {
        String text(VanillaTitle t, String caption, Opt o, String stored);
    }

    /** One option: its options.txt key, caption key, default, and how it shows and changes. */
    abstract static class Opt {
        final String key, caption, def;
        final Label label;

        Opt(String key, String caption, String def, Label label) {
            this.key = key;
            this.caption = caption;
            this.def = def;
            this.label = label;
        }

        String stored(NavOptions o) {
            String v = o.get(key, def);
            return v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2 ? v.substring(1, v.length() - 1) : v;
        }

        String text(VanillaTitle t, NavOptions o) {
            return label.text(t, t.tr(caption), this, stored(o));
        }
    }

    /** A cycle button over stored values (booleans, enums by id or name, small int ranges). */
    static final class Cycle extends Opt {
        final String[] values;

        Cycle(String key, String caption, String def, String[] values, Label label) {
            super(key, caption, def, label);
            this.values = values;
        }

        boolean quoted;

        void next(NavOptions o, boolean back) {
            String cur = stored(o);
            int i = 0;
            for (int k = 0; k < values.length; k++) {
                if (values[k].equals(cur)) {
                    i = k;
                }
            }
            String v = values[Math.floorMod(i + (back ? -1 : 1), values.length)];
            o.set(key, quoted ? "\"" + v + "\"" : v);
        }
    }

    /** A slider: stored value to and from 0..1 like the option's value set. */
    abstract static class Slide extends Opt {
        Slide(String key, String caption, String def, Label label) {
            super(key, caption, def, label);
        }

        abstract double toSlider(String stored);

        abstract String fromSlider(double s);
    }

    /** OptionInstance.IntRange (optionally mapped like framerate x10): the game's +0.5 slider mapping. */
    static class IntSlide extends Slide {
        final int min, max;
        final int mul, div;
        final boolean asDouble;

        IntSlide(String key, String caption, String def, int min, int max, Label label) {
            this(key, caption, def, min, max, 1, 1, false, label);
        }

        IntSlide(String key, String caption, String def, int min, int max, int mul, int div, boolean asDouble, Label label) {
            super(key, caption, def, label);
            this.min = min;
            this.max = max;
            this.mul = mul;
            this.div = div;
            this.asDouble = asDouble;
        }

        int raw(String stored) {
            try {
                double v = Double.parseDouble(stored);
                return (int) Math.round(v * div / mul);
            } catch (NumberFormatException e) {
                return min;
            }
        }

        @Override
        double toSlider(String stored) {
            int v = Math.max(min, Math.min(max, raw(stored)));
            if (v == min) {
                return 0;
            }
            return v == max ? 1 : (v + 0.5 - min) / (max + 1.0 - min);
        }

        @Override
        String fromSlider(double s) {
            if (s >= 1.0) {
                s = 0.99999F;
            }
            int v = (int) Math.floor(min + s * (max + 1.0 - min));
            if (asDouble) {
                return Double.toString((double) v * mul / div);
            }
            return Integer.toString(v * mul / div);
        }
    }

    /** OptionInstance.UnitDouble, optionally through a curve (fovEffectScale stores the square of the slider). */
    static final class UnitSlide extends Slide {
        final DoubleUnaryOperator toStored, toSlide;

        UnitSlide(String key, String caption, String def, Label label) {
            this(key, caption, def, label, d -> d, d -> d);
        }

        UnitSlide(String key, String caption, String def, Label label, DoubleUnaryOperator toStored, DoubleUnaryOperator toSlide) {
            super(key, caption, def, label);
            this.toStored = toStored;
            this.toSlide = toSlide;
        }

        @Override
        double toSlider(String stored) {
            try {
                return Math.max(0, Math.min(1, toSlide.applyAsDouble(Double.parseDouble(stored))));
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        @Override
        String fromSlider(double s) {
            return Double.toString(toStored.applyAsDouble(s));
        }
    }

    /** Mouse wheel sensitivity: IntRange(-200, 100) through 10^(i/100), shown with two decimals. */
    static final class LogSlide extends Slide {
        LogSlide(String key, String caption, String def, Label label) {
            super(key, caption, def, label);
        }

        @Override
        double toSlider(String stored) {
            try {
                int i = (int) Math.round(Math.log10(Double.parseDouble(stored)) * 100);
                i = Math.max(-200, Math.min(100, i));
                if (i == -200) {
                    return 0;
                }
                return i == 100 ? 1 : (i + 0.5 + 200) / 301.0;
            } catch (NumberFormatException e) {
                return 0;
            }
        }

        @Override
        String fromSlider(double s) {
            if (s >= 1.0) {
                s = 0.99999F;
            }
            int i = (int) Math.floor(-200 + s * 301.0);
            return Double.toString(Math.pow(10.0, i / 100.0));
        }
    }

    // ---------------------------------------------------------------- labels (Options.genericValueLabel and friends)

    static String generic(VanillaTitle t, String caption, String value) {
        return t.fmt("options.generic_value", caption, value);
    }

    static String onOff(VanillaTitle t, boolean on) {
        return t.tr(on ? "options.on" : "options.off");
    }

    static double d(String s) {
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static final Label BOOL = (t, c, o, v) -> generic(t, c, onOff(t, "true".equals(v)));
    static final Label PERCENT = (t, c, o, v) -> t.fmt("options.percent_value", c, (int) (d(v) * 100.0));
    static final Label PERCENT_OR_OFF = (t, c, o, v) -> d(v) == 0 ? generic(t, c, onOff(t, false)) : PERCENT.text(t, c, o, v);
    static final Label VOLUME = PERCENT_OR_OFF;
    static final Label GENERIC_INT = (t, c, o, v) -> generic(t, c, Integer.toString((int) d(v)));
    static final Label GENERIC_OR_OFF = (t, c, o, v) -> d(v) == 0 ? generic(t, c, onOff(t, false)) : GENERIC_INT.text(t, c, o, v);
    static final Label CHUNKS = (t, c, o, v) -> generic(t, c, t.fmt("options.chunks", (int) d(v)));

    static Label names(String... keys) {
        return (t, c, o, v) -> {
            String[] vals = ((Cycle) o).values;
            for (int i = 0; i < vals.length; i++) {
                if (vals[i].equals(v)) {
                    return generic(t, c, t.tr(keys[i]));
                }
            }
            return generic(t, c, v);
        };
    }

    static Cycle bool(String key, String caption, boolean def) {
        return new Cycle(key, caption, Boolean.toString(def), new String[]{"false", "true"}, BOOL);
    }

    static Cycle ids(String key, String caption, int def, String... names) {
        String[] v = new String[names.length];
        for (int i = 0; i < v.length; i++) {
            v[i] = Integer.toString(i);
        }
        return new Cycle(key, caption, Integer.toString(def), v, names(names));
    }

    // ---------------------------------------------------------------- the option sets of the screens

    static Opt fov() {
        return new IntSlide("fov", "options.fov", "0.0", 30, 110, 1, 1, false, (t, c, o, v) -> {
            int f = (int) (d(v) * 40.0 + 70.0);
            return f == 70 ? generic(t, c, t.tr("options.fov.min")) : f == 110 ? generic(t, c, t.tr("options.fov.max")) : generic(t, c, Integer.toString(f));
        }) {
            @Override
            int raw(String stored) {
                return (int) (d(stored) * 40.0 + 70.0);
            }

            @Override
            String fromSlider(double s) {
                if (s >= 1.0) {
                    s = 0.99999F;
                }
                int f = (int) Math.floor(30 + s * 81.0);
                return Double.toString((f - 70.0) / 40.0);
            }
        };
    }

    static Opt guiScale(int maxScale) {
        String[] v = new String[maxScale + 1];
        for (int i = 0; i <= maxScale; i++) {
            v[i] = Integer.toString(i);
        }
        return new Cycle("guiScale", "options.guiScale", "0", v,
                (t, c, o, s) -> generic(t, c, "0".equals(s) ? t.tr("options.guiScale.auto") : s));
    }

    static List<Opt> video(int maxScale) {
        List<Opt> l = new ArrayList<>();
        l.add(new Cycle("graphicsMode", "options.graphics", "1", new String[]{"0", "1", "2"},
                names("options.graphics.fast", "options.graphics.fancy", "options.graphics.fabulous")));
        l.add(new IntSlide("renderDistance", "options.renderDistance", "12", 2, maxDistance(), CHUNKS));
        l.add(ids("prioritizeChunkUpdates", "options.prioritizeChunkUpdates", 0, "options.prioritizeChunkUpdates.none",
                "options.prioritizeChunkUpdates.byPlayer", "options.prioritizeChunkUpdates.nearby"));
        l.add(new IntSlide("simulationDistance", "options.simulationDistance", "12", 5, maxDistance(), CHUNKS));
        l.add(bool("ao", "options.ao", true));
        l.add(new IntSlide("maxFps", "options.framerateLimit", "120", 1, FpsCap.steps(), (t, c, o, v) -> (int) d(v) == FpsCap.UNLIMITED
                ? generic(t, c, t.tr("options.framerateLimit.max")) : generic(t, c, t.fmt("options.framerate", (int) d(v)))) {
            @Override
            int raw(String stored) {
                return FpsCap.step((int) d(stored));
            }

            @Override
            String fromSlider(double s) {
                return Integer.toString(FpsCap.value(Integer.parseInt(super.fromSlider(s))));
            }
        });
        l.add(bool("enableVsync", "options.vsync", true));
        l.add(bool("bobView", "options.viewBobbing", true));
        l.add(guiScale(maxScale));
        l.add(ids("attackIndicator", "options.attackIndicator", 1, "options.off", "options.attack.crosshair", "options.attack.hotbar"));
        l.add(new UnitSlide("gamma", "options.gamma", "0.5", (t, c, o, v) -> {
            int i = (int) (d(v) * 100.0);
            return i == 0 ? generic(t, c, t.tr("options.gamma.min")) : i == 50 ? generic(t, c, t.tr("options.gamma.default"))
                    : i == 100 ? generic(t, c, t.tr("options.gamma.max")) : generic(t, c, Integer.toString(i));
        }));
        l.add(new Cycle("renderClouds", "options.renderClouds", "true", new String[]{"false", "fast", "true"},
                names("options.off", "options.clouds.fast", "options.clouds.fancy")));
        l.add(bool("fullscreen", "options.fullscreen", false));
        l.add(ids("particles", "options.particles", 0, "options.particles.all", "options.particles.decreased", "options.particles.minimal"));
        l.add(new IntSlide("mipmapLevels", "options.mipmapLevels", "4", 0, 4, GENERIC_OR_OFF));
        l.add(bool("entityShadows", "options.entityShadows", true));
        l.add(new UnitSlide("screenEffectScale", "options.screenEffectScale", "1.0", PERCENT_OR_OFF));
        l.add(new IntSlide("entityDistanceScaling", "options.entityDistanceScaling", "1.0", 2, 20, 1, 4, true, PERCENT));
        l.add(new UnitSlide("fovEffectScale", "options.fovEffectScale", "1.0", PERCENT_OR_OFF, s -> s * s, Math::sqrt));
        l.add(bool("showAutosaveIndicator", "options.autosaveIndicator", true));
        l.add(new UnitSlide("glintSpeed", "options.glintSpeed", "0.5", PERCENT_OR_OFF));
        l.add(new UnitSlide("glintStrength", "options.glintStrength", "0.75", PERCENT_OR_OFF));
        l.add(new IntSlide("menuBackgroundBlurriness", "options.accessibility.menu_background_blurriness", "5", 0, 10, GENERIC_OR_OFF));
        return l;
    }

    static Opt biomeBlend() {
        return new IntSlide("biomeBlendRadius", "options.biomeBlendRadius", "2", 0, 7,
                (t, c, o, v) -> generic(t, c, t.tr("options.biomeBlendRadius." + ((int) d(v) * 2 + 1))));
    }

    /** Options: 32 chunks with a heap of 1 GB or more, else 16. */
    static int maxDistance() {
        return Runtime.getRuntime().maxMemory() >= 1000000000L ? 32 : 16;
    }

    static final String[] SOUNDS = {"master", "music", "record", "weather", "block", "hostile", "neutral", "player", "ambient", "voice"};

    static Opt sound(String name) {
        return new UnitSlide("soundCategory_" + name, "soundCategory." + name, "1.0", VOLUME);
    }

    static List<Opt> soundButtons() {
        return List.of(bool("showSubtitles", "options.showSubtitles", false), bool("directionalAudio", "options.directionalAudio", false));
    }

    static List<Opt> controls() {
        Label hold = (t, c, o, v) -> generic(t, c, t.tr("true".equals(v) ? "options.key.toggle" : "options.key.hold"));
        return List.of(new Cycle("toggleCrouch", "key.sneak", "false", new String[]{"false", "true"}, hold),
                new Cycle("toggleSprint", "key.sprint", "false", new String[]{"false", "true"}, hold),
                bool("autoJump", "options.autoJump", false), bool("operatorItemsTab", "options.operatorItemsTab", false));
    }

    static Label pixels(java.util.function.DoubleToIntFunction px) {
        return (t, c, o, v) -> t.fmt("options.pixel_value", c, px.applyAsInt(d(v)));
    }

    static Opt narrator() {
        Cycle c = ids("narrator", "options.narrator", 0, "options.narrator.off", "options.narrator.all", "options.narrator.chat", "options.narrator.system");
        Label byName = c.label;
        // Options.narrator: "Not Available" when the system has no narrator (the game shows that instead of the value).
        return new Cycle(c.key, c.caption, c.def, c.values, (t, cap, o, v) -> Nav.narratorAvailable() ? byName.text(t, cap, o, v)
                : generic(t, cap, t.tr("options.narrator.notavailable")));
    }

    static Opt chatOpacity() {
        return new UnitSlide("chatOpacity", "options.chat.opacity", "1.0", (t, c, o, v) -> t.fmt("options.percent_value", c, (int) ((d(v) * 0.9 + 0.1) * 100.0)));
    }

    static Opt textBackgroundOpacity() {
        return new UnitSlide("textBackgroundOpacity", "options.accessibility.text_background_opacity", "0.5", PERCENT);
    }

    static Opt chatLineSpacing() {
        return new UnitSlide("chatLineSpacing", "options.chat.line_spacing", "0.0", PERCENT);
    }

    static Opt chatDelay() {
        return new IntSlide("chatDelay", "options.chat.delay_instant", "0.0", 0, 60, 1, 10, true,
                (t, c, o, v) -> d(v) <= 0 ? t.fmt("options.chat.delay_none") : t.fmt("options.chat.delay", String.format(Locale.ROOT, "%.1f", d(v))));
    }

    /** ChatOptionsScreen. */
    static List<Opt> chat() {
        return List.of(ids("chatVisibility", "options.chat.visibility", 0, "options.chat.visibility.full", "options.chat.visibility.system",
                        "options.chat.visibility.hidden"),
                bool("chatColors", "options.chat.color", true), bool("chatLinks", "options.chat.links", true),
                bool("chatLinksPrompt", "options.chat.links.prompt", true), chatOpacity(), textBackgroundOpacity(),
                new UnitSlide("chatScale", "options.chat.scale", "1.0", PERCENT_OR_OFF), chatLineSpacing(), chatDelay(),
                new UnitSlide("chatWidth", "options.chat.width", "1.0", pixels(v -> (int) Math.floor(v * 280 + 40))),
                new UnitSlide("chatHeightFocused", "options.chat.height.focused", "1.0", pixels(v -> (int) Math.floor(v * 160 + 20))),
                new UnitSlide("chatHeightUnfocused", "options.chat.height.unfocused", "0.4375", pixels(v -> (int) Math.floor(v * 160 + 20))),
                narrator(), bool("autoSuggestions", "options.autoSuggestCommands", true), bool("hideMatchedNames", "options.hideMatchedNames", true),
                bool("reducedDebugInfo", "options.reducedDebugInfo", false), bool("onlyShowSecureChat", "options.onlyShowSecureChat", false));
    }

    /** AccessibilityOptionsScreen. */
    static List<Opt> accessibility() {
        List<Opt> v = video(1);
        java.util.function.Function<String, Opt> fromVideo = k -> v.stream().filter(o -> o.key.equals(k)).findFirst().orElseThrow();
        List<Opt> c = controls();
        return List.of(narrator(), bool("showSubtitles", "options.showSubtitles", false), bool("highContrast", "options.accessibility.high_contrast", false),
                bool("autoJump", "options.autoJump", false), fromVideo.apply("menuBackgroundBlurriness"), textBackgroundOpacity(),
                new Cycle("backgroundForChatOnly", "options.accessibility.text_background", "true", new String[]{"false", "true"},
                        names("options.accessibility.text_background.everywhere", "options.accessibility.text_background.chat")),
                chatOpacity(), chatLineSpacing(), chatDelay(),
                new IntSlide("notificationDisplayTime", "options.notifications.display_time", "1.0", 5, 100, 1, 10, true,
                        (t, cap, o, s) -> generic(t, cap, t.fmt("options.multiplier", Double.toString(d(s))))),
                fromVideo.apply("bobView"), c.get(0), c.get(1), fromVideo.apply("screenEffectScale"), fromVideo.apply("fovEffectScale"),
                new UnitSlide("darknessEffectScale", "options.darknessEffectScale", "1.0", PERCENT_OR_OFF, x -> x * x, Math::sqrt),
                new UnitSlide("damageTiltStrength", "options.damageTiltStrength", "1.0", PERCENT_OR_OFF),
                fromVideo.apply("glintSpeed"), fromVideo.apply("glintStrength"), bool("hideLightningFlashes", "options.hideLightningFlashes", false),
                bool("darkMojangStudiosBackground", "options.darkMojangStudiosBackgroundColor", false),
                new UnitSlide("panoramaScrollSpeed", "options.accessibility.panorama_speed", "1.0", PERCENT),
                bool("hideSplashTexts", "options.hideSplashTexts", false), bool("narratorHotkey", "options.accessibility.narrator_hotkey", true));
    }

    static final String[] PARTS = {"cape", "jacket", "left_sleeve", "right_sleeve", "left_pants_leg", "right_pants_leg", "hat"};

    /** SkinCustomizationScreen: every model part on or off, then the main hand. */
    static List<Opt> skin() {
        List<Opt> l = new ArrayList<>();
        for (String p : PARTS) {
            l.add(bool("modelPart_" + p, "options.modelPart." + p, true));
        }
        Cycle hand = new Cycle("mainHand", "options.mainHand", "\"right\"", new String[]{"left", "right"},
                names("options.mainHand.left", "options.mainHand.right"));
        hand.quoted = true;
        l.add(hand);
        return l;
    }

    static List<Opt> mouse(boolean raw) {
        List<Opt> l = new ArrayList<>();
        l.add(new UnitSlide("mouseSensitivity", "options.sensitivity", "0.5", (t, c, o, v) -> {
            double s = d(v);
            return s == 0 ? generic(t, c, t.tr("options.sensitivity.min")) : s == 1.0 ? generic(t, c, t.tr("options.sensitivity.max"))
                    : t.fmt("options.percent_value", c, (int) (s * 2.0 * 100.0));
        }));
        l.add(bool("invertYMouse", "options.invertMouse", false));
        l.add(new LogSlide("mouseWheelSensitivity", "options.mouseWheelSensitivity", "1.0",
                (t, c, o, v) -> generic(t, c, String.format(Locale.ROOT, "%.2f", d(v)))));
        l.add(bool("discrete_mouse_scroll", "options.discrete_mouse_scroll", false));
        l.add(bool("touchscreen", "options.touchscreen", false));
        if (raw) {
            l.add(bool("rawMouseInput", "options.rawMouseInput", true));
        }
        return l;
    }
}
