package ee.vance.antimatter.boot;

import com.google.gson.JsonParser;
import com.google.gson.stream.JsonReader;
import com.mojang.serialization.JsonOps;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.client.StartupVideo;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.early.Instant;
import ee.vance.antimatter.mixin.instantnav.JoinMultiplayerScreenAccess;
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
import net.minecraft.client.gui.screens.LanguageSelectScreen;
import net.minecraft.client.gui.screens.MouseSettingsScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.SoundOptionsScreen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.client.gui.screens.controls.ControlsScreen;
import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.io.StringReader;
import java.util.Map;
import java.util.function.Function;
import java.lang.reflect.Proxy;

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
        if (languageReload && mc.getOverlay() == null) {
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
                        Log.info("Instant home: running the queued Play");
                        e.joinWorld();
                    }
                }
                case "server" -> press(s, "selectServer.select");
                case "direct" -> {
                    Log.info("Instant home: running the queued direct connection");
                    ConnectScreen.startConnecting(s, mc, ServerAddress.parseString(h.arg()),
                            new ServerData(I18n.get("selectServer.defaultName"), h.arg(), false), false);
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
        for (GuiEventListener l : ls) {
            if (l instanceof AbstractButton b && b.visible && b.active && matches(b, key)) {
                return b;
            }
            if (depth < 3 && l instanceof net.minecraft.client.gui.components.events.ContainerEventHandler c) {
                AbstractButton in = find(c.children(), key, depth + 1);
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
                s = new net.minecraft.client.gui.screens.AccessibilityOptionsScreen(s, o);
                continue;
            }
            switch (id) {
                case "options" -> s = new OptionsScreen(s, o);
                case "video" -> {
                    // This constructor reads the GPU warning manager through its parent in 1.20.1.
                    if (s != title) s.init(mc, mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight());
                    s = new VideoSettingsScreen(s, o);
                }
                case "sound" -> s = new SoundOptionsScreen(s, o);
                case "controls" -> s = new ControlsScreen(s, o);
                case "mouse" -> s = new MouseSettingsScreen(s, o);
                case "skin" -> s = new net.minecraft.client.gui.screens.options.SkinCustomizationScreen(s, o);
                case "online" -> s = net.minecraft.client.gui.screens.OnlineOptionsScreen.createOnlineOptionsScreen(mc, s, o);
                case "chat" -> s = new net.minecraft.client.gui.screens.ChatOptionsScreen(s, o);
                case "accessibility" -> s = new net.minecraft.client.gui.screens.AccessibilityOptionsScreen(s, o);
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

    /** In this version the visitor type of Options.processOptions is package-private.
     * Recognise it by its signature in all three naming schemes. Use the codec of the actual option. */
    private static void applyOptions(Minecraft mc, Map<String, String> changed) throws ReflectiveOperationException {
        Options o = mc.options;
        String before = o.languageCode;
        for (var m : Options.class.getDeclaredMethods()) {
            if (m.getParameterCount() != 1 || m.getReturnType() != void.class) continue;
            Class<?> visitor = m.getParameterTypes()[0];
            if (visitor.getDeclaringClass() != Options.class || !visitor.isInterface()) continue;
            if (java.util.Arrays.stream(visitor.getDeclaredMethods()).noneMatch(x ->
                    x.getParameterCount() == 2 && x.getParameterTypes()[1] == OptionInstance.class)) continue;
            m.setAccessible(true);
            Object target = Proxy.newProxyInstance(visitor.getClassLoader(), new Class<?>[] {visitor}, (self, method, args) -> {
                if (args == null || args.length < 2 || !(args[0] instanceof String key)) return null;
                String text = changed.get(key);
                Object old = args[1];
                if (text == null) return old;
                try {
                    if (old instanceof OptionInstance<?> option) parse(option, text);
                    else if (args.length == 4 && args[2] instanceof Function<?, ?> parse) return convert(parse, text);
                    else if (old instanceof Integer) return Integer.parseInt(text);
                    else if (old instanceof Boolean) return Boolean.parseBoolean(text);
                    else if (old instanceof Float) return Float.parseFloat(text);
                    else if (old instanceof String) return text;
                } catch (RuntimeException invalid) {
                    Log.info("Instant home: keeping the game's value for " + key);
                }
                return old;
            });
            m.invoke(o, target);
            if (!o.languageCode.equals(before)) languageReload = true;
            o.save();
            return;
        }
        throw new NoSuchMethodException("Options visitor");
    }

    @SuppressWarnings("unchecked")
    private static Object convert(Function<?, ?> fn, String value) {
        return ((Function<String, ?>) fn).apply(value);
    }

    private static <T> void parse(OptionInstance<T> option, String text) {
        var element = JsonParser.parseReader(new JsonReader(new StringReader(text.isEmpty() ? "\"\"" : text)));
        option.codec().parse(JsonOps.INSTANCE, element).result().ifPresent(option::set);
    }
}
