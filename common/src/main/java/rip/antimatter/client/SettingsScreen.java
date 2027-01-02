package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Live;
import rip.antimatter.fg.FgOption;
import rip.antimatter.early.Glow;
import rip.antimatter.early.GlowSigns;
import rip.antimatter.early.VideoPages;
import rip.antimatter.early.VideoTabs;
import rip.antimatter.early.HardwareDefaults;
import rip.antimatter.hud.FpsOverlay;
import rip.antimatter.terrain.FarTerrainOption;
import rip.antimatter.terrain.FogCullOption;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;

/** Shared by Video Settings and the Mods list. Only the short list of live controls may change a running renderer. */
public final class SettingsScreen {
    private static Function<Screen, Screen> shaderPacks;

    public static void registerShaderPacks(Function<Screen, Screen> factory) {
        shaderPacks = factory;
    }

    /** The shader pack add-on registered its screen: rows for shader packs are shown. */
    static boolean shaderPacksInstalled() {
        return shaderPacks != null;
    }

    /** What the add-on has registered, to see which one it is. */
    static Class<?> packsSource() {
        return shaderPacks.getClass();
    }

    enum Area {
        SMOOTH("Frame pacing", "Mouse movement, frame timing and background work."),
        WORLD("Terrain & light", "Chunk drawing, uploads, visibility and lighting."),
        THINGS("Rendering & HUD", "Entities, particles, models, weather, text and the game interface."),
        LOADING("Loading & menus", "Startup, instant menus, opening worlds and quitting."),
        SERVER("Simulation", "World generation, server ticks, mobs, recipes and event handling."),
        MEMORY("Memory", "Shared data, lazy models and caches."),
        DIAGNOSTICS("Diagnostics", "Overlay support, F3 counters, timing tools and safety checks."),
        TUNING("Fine tuning", "Set limits for memory, loading and rendering.");

        final String title;
        final String what;

        Area(String title, String what) {
            this.title = title;
            this.what = what;
        }

        static Area of(Feature f) {
            if (f.id.startsWith("shaders.") && shaderPacks == null) return null;
            if (f == Feature.ANTI_ALIAS || f == Feature.FRAMEGEN || f == Feature.TERRAIN_FOG_CULL || f == Feature.RENDER_SCALE || f == Feature.FAR_TERRAIN || f == Feature.DISTANT_LAND || f == Feature.CAPE_PHYSICS) {
                return null; // quick controls, and what has its place on the capes' page
            }
            return GROUPS[VideoTabs.group(f.id)];
        }

        private static final Area[] GROUPS = values();

        /** Only safe default switches participate in the bulk action. Opt-ins always require individual selection. */
        List<Feature> members() {
            List<Feature> out = new ArrayList<>();
            for (Feature f : rip.antimatter.plain.LeftOut.here()) {
                if (of(f) == this && standard(f) && !inGraphics(f)) {
                    out.add(f);
                }
            }
            return out;
        }

        private static boolean standard(Feature f) {
            return f.defaultOn && f.tier != Feature.Tier.T3 && f.tier != Feature.Tier.T2;
        }
    }

    private final List<Row> rows = new ArrayList<>();
    private final EnumSet<Area> expanded = EnumSet.noneOf(Area.class);
    private final Options options;
    private final VideoList list;
    private final Screen parent;
    private boolean pending;

    SettingsScreen(VideoList list, Screen parent, Options options) {
        this.list = list;
        this.parent = parent;
        this.options = options;
    }

    private Button benchmark() {
        return explained(Button.builder(Component.literal(Say.t(VideoTabs.BENCHMARK)), x -> {
            list.applyUnsavedChanges();
            Minecraft.getInstance().setScreen(BenchmarkScreen.start(parent, null));
        }).width(310).build(), "Measures your frame rate in a few tests, with or without shaders, and makes a picture of the result.");
    }

    public static Button packsButton(Screen parent, Runnable before, int width) {
        if (shaderPacks == null) return null;
        return Button.builder(Component.literal(Say.t("Shader Packs...")), b -> {
            before.run();
            Minecraft.getInstance().setScreen(shaderPacks.apply(parent));
        }).width(width).build();
    }

    void expand(int groups) {
        for (Area a : Area.values()) if ((groups & (1 << a.ordinal())) != 0) expanded.add(a);
    }

    int groups() {
        int open = 0;
        for (Area a : expanded) open |= 1 << a.ordinal();
        return open;
    }

    void begin() {
        rows.clear();
    }

    /** One control of a page ({@link VideoPages}), half a row wide or a whole one; null when this computer or version does not have it. */
    AbstractWidget control(String key) {
        boolean land = Config.fileValue(Feature.DISTANT_LAND);
        return switch (key) {
            case VideoPages.BENCHMARK -> benchmark();
            case VideoPages.SHOW_FPS -> FpsOverlay.option().createButton(options, 0, 0, 150);
            case VideoPages.PACKS -> explained(packsButton(parent, list::applyUnsavedChanges, 150), VideoPages.help(key));
            case "terrain.distantLand" -> explained(switched(Feature.DISTANT_LAND, "Distant Land"), VideoPages.help(key));
            case "land.distance" -> land ? LandOptions.distance().createButton(options, 0, 0, 150) : null;
            case "land.detail" -> land ? LandOptions.detail().createButton(options, 0, 0, 150) : null;
            case "land.speed" -> land ? LandOptions.speed().createButton(options, 0, 0, 150) : null;
            case "land.fog" -> land ? LandOptions.fog().createButton(options, 0, 0, 150) : null;
            case HardwareDefaults.SCALE_KEY -> RenderScaleOption.option().createButton(options, 0, 0, 150);
            case HardwareDefaults.SHARPEN_KEY -> SharpenOption.option().createButton(options, 0, 0, 150);
            case HardwareDefaults.SMOOTH_KEY -> explained(switched(Feature.ANTI_ALIAS, "Anti-Aliasing"), "Draws smooth edges and stops distant snow, leaves and stairs from flickering while you move. It puts the last few frames together, and it also brings back the detail of a smaller picture when Render Scale is below 100 percent. Antimatter Cinema and Vivid use it too, other shader packs have their own.");
            case HardwareDefaults.SHADOW_KEY -> shaderPacksInstalled() ? ShadowQualityOption.option().createButton(options, 0, 0, 150) : null;
            case HardwareDefaults.SHADOW_REUSE_KEY -> shaderPacksInstalled() ? plainRow("Shadow Reuse", "Shader packs draw the shadows of the land every few frames while the sun and you move, which is faster. OFF draws them in every frame, so shadows move without steps.",
                    () -> status(Config.shadowReuse), () -> shadowReuse(!Config.shadowReuse)).sign(HardwareDefaults.SHADOW_KEY) : null;
            case HardwareDefaults.FAST_KEY -> FastRenderingOption.there() ? FastRenderingOption.option().createButton(options, 0, 0, 150) : null;
            case "terrain.occlusion" -> switched(Feature.TERRAIN_OCCLUSION, "Terrain Culling");
            case "render.entityCull" -> switched(Feature.ENTITY_CULL, "Entity Culling");
            case "ui.loadingFade" -> explained(switched(Feature.LOADING_FADE, "Loading Screen Fade"), "Fades the loading screen of a resource pack in and out as Minecraft does. OFF closes it the moment loading is done.");
            case "cosmetics.tabStar" -> explained(switched(Feature.TAB_STAR, "Player List Star"), "Shows a star in the player list in front of everybody who plays with Antimatter, and shows yours to them. For this the game sends scrambled forms of your player ID and of those in the list to vancevoj.com. OFF sends nothing and removes yours.");
            case VideoPages.ZOOM -> plainRow("Zoom", Say.t("Zooms in while you hold {}. You can choose another key in Controls.", ZoomKey.name()) + "\n" + Say.t("Normal is four times as close. With Scroll, you zoom with the mouse wheel while you hold the key."), () -> Zoom.off() ? status(false) : display(Config.zoomMode), () -> {
                Config.zoomMode = next(Zoom.MODES, Config.zoomMode);
                Config.set(Zoom.MODE, Config.zoomMode);
                list.repopulate(list.getScrollAmount()); // the switch beside it comes and goes with it
            }).sign(key).of(() -> Zoom.MODES.indexOf(Config.zoomMode), Zoom.MODES.size());
            case VideoPages.ZOOM_CINEMATIC -> Zoom.off() ? null : plainRow("Cinematic Zoom", "While you zoom, the camera follows the mouse slowly and smoothly. OFF turns it as usual.", () -> status(Config.zoomCinematic), () -> Config.set(Zoom.CINEMATIC, String.valueOf(Config.zoomCinematic = !Config.zoomCinematic))).sign(key);
            case "ui.discord" -> explained(switched(Feature.DISCORD, "Discord Status"), "Shows your friends on Discord that you play with Antimatter: in the menus, in singleplayer or in multiplayer, the version and for how long. It never shows which server or world.");
            case "terrain.leafCull" -> switched(Feature.LEAF_CULL, "Leaf Culling");
            case "terrain.fogCull" -> {
                var fog = FogCullOption.option();
                yield plainRow("Fog Culling", Component.translatable("antimatter.options.fogCull.tooltip").getString(), () -> status(fog.get()), () -> fog.set(!fog.get())).sign(key);
            }
            case "terrain.farTerrain" -> {
                var far = FarTerrainOption.option();
                Row row = new Row("Distant Terrain", Component.translatable("antimatter.options.farTerrain.tooltip").getString(), () -> FarTerrainOption.caption(far.get()), () -> {
                    far.set(far.get().next());
                    list.refresh();
                }, 150).plain().sign(key).of(() -> far.get().ordinal(), far.get().getDeclaringClass().getEnumConstants().length);
                rows.add(row);
                yield row;
            }
            case "frame.generation" -> FgOption.option().createButton(options, 0, 0, 150);
            case Config.MENU_BLUR_KEY -> InventoryBlur.menu().createButton(options, 0, 0, 150);
            case "inventory.blur" -> InventoryBlur.option().createButton(options, 0, 0, 150);
            case "inventory.dimming" -> InventoryDimming.option().createButton(options, 0, 0, 150);
            case "theme.settings" -> plainRow("Theme in Settings", "Antimatter's look for Video Settings and the shader screens.", () -> status(Config.themeSettings), () -> Config.set("theme.settings", String.valueOf(Config.themeSettings = !Config.themeSettings)));
            case "theme.game" -> plainRow("Theme in All Menus", "Antimatter's look for all of Minecraft's menus, inventories and the F3 screen.", () -> status(Config.themeGame), () -> Config.set("theme.game", String.valueOf(Config.themeGame = !Config.themeGame)));
            case rip.antimatter.early.Tint.KEY -> new ColorWidget();
            case VideoPages.LOADING -> {
                Row row = new Row("Loading Screen", "The picture while the game starts and while resource packs are loaded.", () -> Config.loadingScreen ? "Antimatter" : "Minecraft", () -> {
                    Config.setLoadingScreen(!Config.loadingScreen);
                    list.refresh();
                }, 150).plain().sign(key).of(() -> Config.loadingScreen ? 0 : 1, 2);
                rows.add(row);
                yield row;
            }
            case "hud.corner" -> plainRow("Overlay Position", "Choose a corner for the overlay.", this::corner, this::nextCorner).sign(key).of(() -> Math.max(0, CORNERS.indexOf(Config.hudCorner)), 4);
            case "hud.size" -> plainRow("Overlay Size", "Normal follows your GUI scale.", () -> display(Config.hudSize), this::nextSize).sign(key).of(() -> SIZES.indexOf(Config.hudSize), 3);
            default -> null;
        };
    }

    private static <T extends AbstractWidget> T explained(T w, String words) {
        if (w != null) {
            w.setTooltip(Tooltip.create(Component.literal(Say.t(words))));
            w.setTooltipDelay(420);
        }
        return w;
    }

    private static final List<String> CORNERS = List.of("left", "right", "bottomRight", "bottomLeft"), SIZES = List.of("small", "normal", "large");

    private String corner() {
        return switch (Config.hudCorner) {
            case "right" -> "Top right";
            case "bottomLeft" -> "Bottom left";
            case "bottomRight" -> "Bottom right";
            default -> "Top left";
        };
    }

    private void nextCorner() {
        Config.hudCorner = next(CORNERS, Config.hudCorner);
        if (Config.hudFps.equals("left") || Config.hudFps.equals("right")) {
            Config.hudFps = "fps";
            Config.set("hud.fps", Config.hudFps);
        }
        Config.set("hud.corner", Config.hudCorner);
    }

    private void nextSize() {
        Config.hudSize = next(SIZES, Config.hudSize);
        Config.set("hud.size", Config.hudSize);
    }

    static void shadowReuse(boolean on) {
        if (!Config.overridden(HardwareDefaults.SHADOW_REUSE_KEY)) Config.shadowReuse = on;
        Config.set(HardwareDefaults.SHADOW_REUSE_KEY, String.valueOf(on));
    }

    private Row plainRow(String name, String help, Supplier<String> value, Runnable action) {
        Row row = new Row(name, help, value, () -> {
            action.run();
            list.refresh();
        }, 150).plain();
        rows.add(row);
        return row;
    }

    /** The game's own words for a switch: ON and OFF. */
    private static String status(boolean on) {
        return (on ? net.minecraft.network.chat.CommonComponents.OPTION_ON : net.minecraft.network.chat.CommonComponents.OPTION_OFF).getString();
    }

    /** What the search finds among the features and numbers of the Advanced page. Everything with a place of its own on a page is found there ({@link VideoPages}). */
    List<AbstractWidget> found(String query) {
        List<AbstractWidget> out = new ArrayList<>();
        for (Feature f : rip.antimatter.plain.LeftOut.here()) {
            if ((Area.of(f) != null || f == Feature.CAPE_PHYSICS) && !inGraphics(f) && matches(query, f.id, label(f.id))) out.add(toggle(f, 310));
        }
        for (Config.Tuning t : rip.antimatter.plain.LeftOut.tuning()) if (matches(query, t.key(), label(t.key()))) out.add(tuning(t));
        return out;
    }

    /** All features in groups that open and close. */
    void groupRows() {
        for (Area a : Area.values()) {
            if (size(a) == 0) continue;
            boolean open = expanded.contains(a);
            int row = list.rowHeight(), top = list.children().size() * row;
            Row category = new Row(a.title, a.what, () -> expanded.contains(a) ? "-" : "+", () -> {
                double pos = list.getScrollAmount();
                if (!expanded.remove(a)) {
                    expanded.add(a);
                    pos = Math.max(pos, top - row);
                }
                list.repopulate(pos);
            }, 310).group(() -> lit(a), size(a)).sign("group." + a.ordinal());
            rows.add(category);
            list.addSmall(category, null);
            if (!open) continue;
            if (a == Area.TUNING) rip.antimatter.plain.LeftOut.tuning().forEach(t -> list.addSmall(tuning(t), null));
            else features(a);
        }
    }

    /** How many features of a group are on, and how many there are. */
    private static int lit(Area a) {
        return a == Area.TUNING ? size(a) : (int) shown(a).filter(Config::fileValue).count();
    }

    private static int size(Area a) {
        return a == Area.TUNING ? rip.antimatter.plain.LeftOut.tuning().size() : (int) shown(a).count();
    }

    private static java.util.stream.Stream<Feature> shown(Area a) {
        return rip.antimatter.plain.LeftOut.here().stream().filter(f -> Area.of(f) == a && !inGraphics(f));
    }

    private static boolean matches(String query, String key, String label) {
        return (label + " " + key).toLowerCase(Locale.ROOT).contains(query);
    }

    private void features(Area area) {
        List<Feature> common = area.members();
        if (area != Area.DIAGNOSTICS && !common.isEmpty()) {
            row("Standard features", "Turn this group on or off. Optional settings stay as they are.",
                    () -> common.stream().filter(Config::fileValue).count() + " / " + common.size() + " on",
                    () -> Live.choose(common, !common.stream().allMatch(Config::fileValue)));
        }
        for (Feature f : common) feature(f);
        for (Feature f : rip.antimatter.plain.LeftOut.here()) {
            if (Area.of(f) == area && !Area.standard(f) && !inGraphics(f)) feature(f);
        }
    }

    private static boolean inGraphics(Feature f) {
        return f == Feature.LEAF_CULL || f == Feature.TERRAIN_OCCLUSION || f == Feature.ENTITY_CULL;
    }

    private void feature(Feature f) {
        list.addSmall(toggle(f, 310), null);
    }

    private static boolean live(Feature f) {
        return f == Feature.DH_LIGHTING || f == Feature.DH_BLEND;
    }

    private Row toggle(Feature f, int width) {
        return toggle(f, width, null);
    }

    private Row switched(Feature f, String name) {
        return toggle(f, 150, name);
    }

    /** With a name, the switch is drawn as the game's own button ("Name: ON"), as on the Graphics page. */
    private Row toggle(Feature f, int width, String plainName) {
        if (live(f)) {
            return liveShader(f, width);
        }
        String caution = switch (f.tier) {
            case T2 -> " May change gameplay.";
            case T3 -> " May change visuals.";
            default -> "";
        };
        String text = help(f.id, f.description) + caution + details(f.id, onOff(Config.recommended(f)), Live.when(f))
                + (Guard.blocked(f) ? "\nUnavailable this session." : "");
        boolean plain = plainName != null;
        Row button = new Row(plain ? plainName : label(f.id), text, () ->
                (Live.waits(f) ? "* " : "") + (plain ? status(Config.fileValue(f)) : onOff(Config.fileValue(f))), () -> {
            Live.choose(List.of(f), !Config.fileValue(f));
            if (f == Feature.DISTANT_LAND && list.searching()) list.repopulate(list.getScrollAmount()); // its sliders come and go with it
            else list.refresh();
        }, width).sign(f.id);
        if (plain) button.plain();
        rows.add(button);
        return button;
    }

    private Row liveShader(Feature f, int width) {
        Row button = new Row(label(f.id), help(f.id, f.description) + "\n\nApplies immediately with Distant Horizons.",
                () -> onOff(f.on()), () -> {
                    Config.setFeature(f, !f.on());
                    list.refresh();
                }, width);
        button.active = !Guard.blocked(f) && !Config.overridden(f.id) && !Config.safeMode();
        rows.add(button);
        return button;
    }

    private Row tuning(Config.Tuning t) {
        String name = label(t.key());
        String text = help(t.key(), t.help()) + details(t.key(), display(t.initial()), "Restart to apply");
        Row row = new Row(name, text, () -> mark(t.key()) + display(Config.fileValue(t)) + (t.choices().isEmpty() ? "..." : ""), () -> {
            edit(t);
            list.refresh();
        }, 310);
        rows.add(row);
        return row;
    }

    void edit(Config.Tuning t) {
        if (t.choices().isEmpty()) Minecraft.getInstance().setScreen(new NumberSettingScreen(parent, label(t.key()), t));
        else Config.set(t.key(), next(t.choices(), Config.fileValue(t)));
    }

    static String help(String key, String fallback) {
        return Component.translatableWithFallback("antimatter.help." + key, fallback).getString();
    }

    private static String details(String key, String initial, String when) {
        return "\n\n" + Say.t("Default {}", Say.t(initial)) + "   /   " + Say.t(when)
                + (Config.overridden(key) ? "\nOverridden at launch." : "");
    }

    private static String mark(String key) {
        return Config.changed(key) ? "* " : "";
    }

    private static String label(String id) {
        return Component.translatableWithFallback("antimatter.setting." + id, id).getString();
    }

    private static String next(List<String> choices, String value) {
        return choices.get((choices.indexOf(value) + 1) % choices.size());
    }

    private static String display(String value) {
        return switch (value) {
            case "true" -> "On";
            case "false" -> "Off";
            case "" -> "?";
            default -> Character.toUpperCase(value.charAt(0)) + value.substring(1);
        };
    }

    private static String onOff(boolean on) {
        return on ? "On" : "Off";
    }

    private void row(String name, String help, Supplier<String> value, Runnable action) {
        Row row = new Row(name, help, value, () -> {
            action.run();
            list.refresh();
        }, 310);
        rows.add(row);
        list.addSmall(row, null);
    }

    void refresh() {
        for (Row row : rows) {
            row.refresh();
        }
        pending = livePending();
        for (Feature f : rip.antimatter.plain.LeftOut.here()) {
            if (!live(f) && Live.waits(f) && f != Feature.FRAMEGEN && f != Feature.TERRAIN_FOG_CULL && f != Feature.FAR_TERRAIN
                    && f != Feature.RENDER_SCALE) {
                pending = true;
                return;
            }
        }
        pending |= rip.antimatter.plain.LeftOut.tuning().stream().anyMatch(t -> Config.changed(t.key()));
    }

    boolean generationPending() {
        return Config.fileValue(Feature.FRAMEGEN) && !Feature.FRAMEGEN.on();
    }

    /** Render scale turned on in the menu while its hooks were left out at launch: it starts with the next launch. */
    boolean scalePending() {
        return Config.fileValue(Feature.RENDER_SCALE) && !Feature.RENDER_SCALE.on() && !Feature.RENDER_SCALE.onAtStart();
    }

    /** Switches with a live control whose choice waits for a restart. */
    boolean livePending() {
        return generationPending() || scalePending();
    }

    boolean pending() {
        return pending;
    }

    /** One of Antimatter's own settings. What it says is read by the narrator as one sentence. */
    private static final class Row extends Button {
        private final String name;
        private final Supplier<String> value;
        private String shown = "";
        /** A setting of a page with two columns, as wide as the game's own. */
        private boolean plain;
        private boolean group;
        private String sign;
        private java.util.function.IntSupplier index = () -> 0, count = () -> 0;

        Row(String name, String help, Supplier<String> value, Runnable action, int width) {
            super(0, 0, width, 20, Component.empty(), button -> action.run(), DEFAULT_NARRATION);
            this.name = name;
            this.value = value;
            setTooltip(Tooltip.create(Component.literal(Say.t(help))));
            setTooltipDelay(420);
        }

        Row plain() {
            plain = true;
            return this;
        }

        /** A group of the Advanced page: one stroke of light for each of its features, bright when it is on. */
        Row group(java.util.function.IntSupplier on, int total) {
            group = true;
            index = on;
            count = () -> total;
            return this;
        }

        Row sign(String key) {
            sign = GlowSigns.of(key);
            return this;
        }

        /** Which of how many values is chosen. */
        Row of(java.util.function.IntSupplier index, int count) {
            this.index = index;
            this.count = () -> count;
            return this;
        }

        void refresh() {
            shown = value.get();
            if (plain) {
                // A change that waits for a restart keeps its mark in front, as the game's buttons place a prefix.
                boolean marked = shown.startsWith("* ");
                setMessage(Component.literal(Say.t((marked ? "* " : "") + name + ": " + (marked ? shown.substring(2) : shown))));
            } else {
                setMessage(Component.literal(Say.t(name) + "  " + Say.t(shown)));
            }
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            if (!GlowUi.on()) {   // the theme is off: the game's own button
                super.renderWidget(g, mouseX, mouseY, partialTick);
                return;
            }
            boolean marked = shown.startsWith("* "), hot = GlowUi.hot(this);
            String v = marked ? shown.substring(2) : shown, n = marked ? "* " + name : name;
            var pen = GlowUi.pen(g, 0);
            var state = GlowUi.state(this);
            if (group) Glow.group(pen, state, getX(), getY(), width, height, name, sign, index.getAsInt(), count.getAsInt(), v.equals("-"), hot);
            else if (v.equalsIgnoreCase("on") || v.equalsIgnoreCase("off") || v.equals(status(true)) || v.equals(status(false)))
                Glow.toggle(pen, state, getX(), getY(), width, height, n, sign, v.equalsIgnoreCase("on") || v.equals(status(true)), active, hot, !plain);
            else Glow.choice(pen, state, getX(), getY(), width, height, n, v, sign, index.getAsInt(), group ? 0 : count.getAsInt(), active, hot, !plain);
            g.flush();
        }
    }
}
