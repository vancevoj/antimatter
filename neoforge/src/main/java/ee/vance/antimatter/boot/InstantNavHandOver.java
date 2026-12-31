package ee.vance.antimatter.boot;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.mojang.serialization.JsonOps;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.client.StartupVideo;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.Instant;
import ee.vance.antimatter.mixin.instantnav.JoinMultiplayerScreenAccess;
import ee.vance.antimatter.mixin.instantnav.OptionsAccess;
import ee.vance.antimatter.mixin.instantnav.SelectWorldScreenAccess;
import ee.vance.antimatter.mixin.instantnav.WorldListEntryAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import net.minecraft.client.gui.screens.options.LanguageSelectScreen;
import net.minecraft.client.gui.screens.options.MouseSettingsScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.SoundOptionsScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.gui.screens.options.controls.ControlsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.StringReader;
import java.util.Map;
import java.util.function.Function;

/**
 * The hand-over from the early menus to the real game: options changed early go through the game's own walk over its
 * options ({@code Options.processOptions}, the same parsing as loading options.txt) and {@code OptionInstance.set},
 * which runs each option's in-game reaction (GUI scale, fullscreen, volume...); a new language is selected and the
 * resources reloaded like the Language screen does. Then the real screens the player was on open, with their parents
 * (Title, Options, Video Settings), the same world or server selected once the real list has it, and a queued action
 * runs through the real button (Play Selected World, Join Server, Create New World, a screen not drawn early).
 */
public final class InstantNavHandOver {
    private static Instant.NavHandOver pending;
    /** The real screen the hand-over opened: a queued action runs only on it (a screen that moved on by itself wins). */
    private static Screen expected;
    private static long deadline;
    private static boolean selectedDone;

    private InstantNavHandOver() {
    }

    static boolean on() {
        return Feature.BOOT_INSTANT_NAV.on() && !Guard.blocked(Feature.BOOT_INSTANT_NAV);
    }

    // ---------------------------------------------------------------- input before the real title

    public static boolean scroll(double dy) {
        try {
            if (on() && Instant.acceptsMenuInput()) {
                Instant.navScroll(dy);
                return true;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT_NAV, t);
        }
        return false;
    }

    public static boolean key(int key, int place, int action, int mods) {
        try {
            // Fullscreen comes before any screen, as in the game.
            if (on() && Instant.acceptsMenuInput() && !Minecraft.getInstance().options.keyFullscreen.matches(key, place)) {
                Instant.navKey(key, action, mods);
                return true;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT_NAV, t);
        }
        return false;
    }

    public static boolean chr(int cp) {
        try {
            if (on() && Instant.acceptsMenuInput()) {
                Instant.navChar(cp);
                return true;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT_NAV, t);
        }
        return false;
    }

    // ---------------------------------------------------------------- the hand-over

    /** What the early menus leave for the hand-over, read before the early window lets go of them (or null). */
    static Instant.NavHandOver capture() {
        try {
            return on() ? Instant.navHandOver() : null;
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT_NAV, t);
            return null;
        }
    }

    /** Runs right after the hand-over to the real title screen ({@code title}), on the game's thread. */
    static void start(Minecraft mc, Screen title, Instant.NavHandOver h) {
        if (h == null) {
            return;
        }
        try {
            // The first start's recommended settings leave what the player chose in the early menus as it is.
            ee.vance.antimatter.client.DeviceSettings.noteEarlyEdits(h.options().keySet());
            ee.vance.antimatter.client.DeviceSettings.noteEarlyEdits(h.videoEdits().keySet());
            var edits = ee.vance.antimatter.client.Goals.early(h.videoEdits(), h.options()); // a preset first, then what was changed after it
            if (!edits.options().isEmpty()) {
                applyOptions(mc, edits.options());
            }
            StartupVideo.apply(edits.video());
            Screen s = open(mc, title, h.path());
            if (s != title) {
                mc.setScreen(s);
            }
            StartupVideo.restore(s, h.video(), "tuning".equals(h.action()) ? h.arg() : null);
            if ("tuning".equals(h.action())) return;
            expected = s;
            Log.info("Instant home: early menus handed over: " + (h.path().isEmpty() ? "title" : h.path())
                    + (h.options().isEmpty() ? "" : ", options " + h.options().keySet())
                    + (h.action() != null ? ", queued " + h.action() + (h.click() != null ? " '" + h.click() + "'" : "") : ""));
            if (h.select() != null || h.action() != null) {
                pending = h;
                selectedDone = h.select() == null;
                deadline = System.nanoTime() + 20_000_000_000L;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_INSTANT_NAV, t);
        }
    }

    private static boolean languageReload;

    /** Each frame after the hand-over until the selection and the queued action are done (lists fill in the background). */
    static void tick(Minecraft mc) {
        if (languageReload && !Deferred.pending() && mc.getOverlay() == null) {
            languageReload = false;
            try {
                mc.getLanguageManager().setSelected(mc.options.languageCode);
                mc.reloadResourcePacks();
                Log.info("Instant home: language chosen in the early menu: " + mc.options.languageCode + ", resources reloaded");
            } catch (Throwable t) {
                Guard.fail(Feature.BOOT_INSTANT_NAV, t);
            }
        }
        Instant.NavHandOver h = pending;
        if (h == null) {
            return;
        }
        try {
            if (System.nanoTime() > deadline) {
                Log.info("Instant home: queued " + h.action() + " dropped, its screen did not get there in time");
                pending = null;
                return;
            }
            Screen s = mc.screen;
            if (s != expected) {
                // The real screen went somewhere by itself (an empty world list opens Create New World): the player
                // is where the game took them, and a click meant for the other screen must not land on this one.
                Log.info("Instant home: queued " + h.action() + " not run, the screen is now " + (s == null ? "none" : s.getClass().getSimpleName()));
                pending = null;
                return;
            }
            if (!selectedDone) {
                if (!select(s, h.select())) {
                    return;
                }
                selectedDone = true;
            }
            if (h.action() == null) {
                pending = null;
                return;
            }
            pending = null;
            switch (h.action()) {
                case "world" -> {
                    if (s instanceof SelectWorldScreen sw && ((SelectWorldScreenAccess) sw).antimatter$list().getSelected()
                            instanceof WorldSelectionList.WorldListEntry e) {
                        Log.info("Instant home: running the queued Play on world " + h.arg());
                        e.joinWorld();
                    }
                }
                case "server" -> press(s, "selectServer.select");
                case "direct" -> {
                    Log.info("Instant home: running the queued direct connection to " + h.arg());
                    ConnectScreen.startConnecting(s, mc, ServerAddress.parseString(h.arg()),
                            new ServerData(I18n.get("selectServer.defaultName"), h.arg(), ServerData.Type.OTHER), false, null);
                }
                case "click" -> press(s, h.click());
                default -> {
                }
            }
        } catch (Throwable t) {
            pending = null;
            Guard.fail(Feature.BOOT_INSTANT_NAV, t);
        }
    }

    private static boolean select(Screen s, String sel) {
        if (sel.startsWith("world:") && s instanceof SelectWorldScreen sw) {
            WorldSelectionList list = ((SelectWorldScreenAccess) sw).antimatter$list();
            String id = sel.substring("world:".length());
            for (WorldSelectionList.Entry e : list.children()) {
                if (e instanceof WorldSelectionList.WorldListEntry w && ((WorldListEntryAccess) (Object) w).antimatter$summary().getLevelId().equals(id)) {
                    list.setSelected(w);
                    return true;
                }
            }
            return false;
        }
        if (sel.startsWith("server:") && s instanceof JoinMultiplayerScreen jm) {
            ServerSelectionList list = ((JoinMultiplayerScreenAccess) jm).antimatter$servers();
            String ip = sel.substring("server:".length());
            for (ServerSelectionList.Entry e : list.children()) {
                if (e instanceof ServerSelectionList.OnlineServerEntry o && o.getServerData().ip.equals(ip)) {
                    jm.setSelected(o);
                    return true;
                }
            }
            return true; // the server list is read at once: not there means it was removed meanwhile
        }
        return true;
    }

    /** Presses the real button with this translation key (else this text), like a click on it. */
    private static void press(Screen s, String key) {
        if (s == null || key == null) {
            return;
        }
        AbstractButton b = find(s.children(), key, 0);
        if (b != null) {
            Log.info("Instant home: running the queued click on '" + b.getMessage().getString() + "'");
            b.onPress();
            return;
        }
        Log.info("Instant home: queued click on '" + key + "' dropped, no button for it there (a slider takes no queued click; its screen is open)");
    }

    /** The button with this key among a screen's widgets, inside lists and their rows too (Controls' Key Binds). */
    private static AbstractButton find(java.util.List<? extends GuiEventListener> ls, String key, int depth) {
        return find(ls, key, depth, java.util.Map.of());
    }

    /** {@code shown}: the options the widgets of this OptionsList row stand for (keys "option:CAPTION", see ScreenExtras). */
    private static AbstractButton find(java.util.List<? extends GuiEventListener> ls, String key, int depth,
                                       java.util.Map<AbstractWidget, net.minecraft.client.OptionInstance<?>> shown) {
        for (GuiEventListener l : ls) {
            if (l instanceof AbstractButton b && b.visible && b.active && (matches(b, key) || ScreenExtras.key(b, shown.get(b)).equals(key))) {
                return b;
            }
            if (depth < 3 && l instanceof net.minecraft.client.gui.components.events.ContainerEventHandler c) {
                AbstractButton in = find(c.children(), key, depth + 1, ScreenExtras.options(c));
                if (in != null) {
                    return in;
                }
            }
        }
        return null;
    }

    private static boolean matches(AbstractWidget w, String key) {
        if (w.getMessage().getContents() instanceof TranslatableContents tc && tc.getKey().equals(key)) {
            return true;
        }
        String text = w.getMessage().getString();
        return text.equals(I18n.get(key)) || text.equals(key);
    }

    /** The real screens for an early path: each one's parent is the previous (Title, Options, Video Settings...). */
    private static Screen open(Minecraft mc, Screen title, String path) {
        Screen s = title;
        Options o = mc.options;
        for (String id : path.split("/")) {
            if (id.equals("accessibility") && s == title) {
                s = new net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen(s, o);
                continue;
            }
            switch (id) {
                case "options" -> s = new OptionsScreen(s, o);
                case "video" -> s = new VideoSettingsScreen(s, mc, o);
                case "sound" -> s = new SoundOptionsScreen(s, o);
                case "controls" -> s = new ControlsScreen(s, o);
                case "mouse" -> s = new MouseSettingsScreen(s, o);
                case "skin" -> s = new net.minecraft.client.gui.screens.options.SkinCustomizationScreen(s, o);
                case "online" -> s = new net.minecraft.client.gui.screens.options.OnlineOptionsScreen(s, o);
                case "chat" -> s = new net.minecraft.client.gui.screens.options.ChatOptionsScreen(s, o);
                case "accessibility" -> s = new net.minecraft.client.gui.screens.options.AccessibilityOptionsScreen(s, o);
                case "language" -> s = new LanguageSelectScreen(s, o, mc.getLanguageManager());
                case "singleplayer" -> s = new SelectWorldScreen(s);
                case "multiplayer" -> s = new JoinMultiplayerScreen(s);
                case "safety" -> s = new net.minecraft.client.gui.screens.multiplayer.SafetyScreen(s);
                default -> {
                    // "wait", "direct": the screen under them is the one to show
                }
            }
        }
        return s;
    }

    /** Options.load's parsing for every changed key, applied with OptionInstance.set (the in-game path), then saved. */
    private static void applyOptions(Minecraft mc, Map<String, String> changed) {
        Options o = mc.options;
        String langBefore = o.languageCode;
        ((OptionsAccess) o).antimatter$process(new Options.FieldAccess() {
            @Override
            public <T> void process(String name, OptionInstance<T> option) {
                String v = changed.get(name);
                if (v == null) {
                    return;
                }
                JsonElement e = JsonParser.parseReader(new JsonReader(new StringReader(v.isEmpty() ? "\"\"" : v)));
                option.codec().parse(JsonOps.INSTANCE, e).ifSuccess(option::set)
                        .ifError(err -> Log.info("Instant home: early option " + name + " not applied: " + err.message()));
            }

            @Override
            public int process(String name, int value) {
                String v = changed.get(name);
                try {
                    return v == null ? value : Integer.parseInt(v);
                } catch (NumberFormatException e) {
                    return value;
                }
            }

            @Override
            public boolean process(String name, boolean value) {
                String v = changed.get(name);
                return v == null ? value : "true".equals(v);
            }

            @Override
            public String process(String name, String value) {
                String v = changed.get(name);
                return v == null ? value : v;
            }

            @Override
            public float process(String name, float value) {
                String v = changed.get(name);
                try {
                    return v == null ? value : Float.parseFloat(v);
                } catch (NumberFormatException e) {
                    return value;
                }
            }

            @Override
            public <T> T process(String name, T value, Function<String, T> fromString, Function<T, String> toString) {
                String v = changed.get(name);
                return v == null ? value : fromString.apply(v);
            }
        });
        if (!o.languageCode.equals(langBefore)) {
            // Like the Language screen's Done, once the two-phase load's background part (if any) is finished.
            languageReload = true;
        }
        o.save();
    }
}
