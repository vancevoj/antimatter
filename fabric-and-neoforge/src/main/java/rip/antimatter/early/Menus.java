package rip.antimatter.early;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

/** The menus behind the buttons of the early title, for the start package: Options, worlds and servers while the game still loads. */
public final class Menus {
    /** The graphics card, for what "Auto" means on this computer. */
    public static volatile String vendor = "", renderer = "";
    private final Nav nav;

    private Menus(Nav nav) {
        this.nav = nav;
    }

    /** Reads texts and letters, some hundredths of a second on a thread of its own. files: "minecraft/...", the file the game would use, or null. */
    public static Menus load(Function<String, byte[]> files, Function<String, List<byte[]>> layers, Path game, Consumer<String> log) {
        Instant.log = log;
        Nav nav = new Nav(new VanillaTitle(files, layers), game);
        Instant.sound(nav.vt, nav.opts.get("soundCategory_master", "1.0"), nav.opts.get("soundCategory_ui", "1.0"), nav.opts.get("soundDevice", ""));
        nav.gui = NavGui.create(nav.vt);
        return new Menus(nav);
    }

    /** The click of a button, for the title too. */
    public static void click() {
        Instant.click();
    }

    /** No more clicks from this copy: its sound device closes, on a thread of its own because that can take a moment. */
    public static void quiet() {
        Thread.ofPlatform().daemon().name("antimatter-early-quiet").start(Instant::realSoundStarting);
    }

    /** The window's size, before the first picture of a menu. */
    public void size(int width, int height) {
        nav.size(width, height);
    }

    private boolean restored;

    /** The first window may already have shown or completed this screen. */
    public void welcome() {
        if (!restored && nav.stack.isEmpty()) nav.push(new Nav.Onboarding(nav));
    }

    public boolean welcoming() {
        return nav.stack.peek() instanceof Nav.Onboarding;
    }

    /** A fault in a menu closes the menus and leaves the title: the picture itself goes on, the game still loads behind it. */
    private void broke(Throwable t) {
        StackTraceElement[] at = t.getStackTrace();
        Instant.log("early menu closed after a fault: " + t + (at.length > 0 ? " at " + at[0] : ""));
        synchronized (nav) {
            nav.stack.clear();
            nav.unqueue();
        }
    }

    private void safely(Runnable input) {
        try {
            input.run();
        } catch (RuntimeException | LinkageError e) {
            broke(e);
        }
    }

    /** Whether the shader add-on is there. */
    static boolean packs(Path game) {
        if (Menus.class.getClassLoader().getResource("rip/antimatter/shaders/AmShaders.class") != null) return true;
        try (var files = Files.newDirectoryStream(game.resolve("mods"), "antimatter-shaders*.jar")) {
            for (Path file : files) if (AddOnFile.fits(file)) return true;
            return false;
        } catch (java.io.IOException none) {
            return false;
        }
    }

    public boolean open() {
        return nav.active();
    }

    /** Opens the menu behind a button of the title. False: only the game has it. */
    public boolean open(String button) {
        String what = switch (button) {
            case "menu.singleplayer" -> "singleplayer";
            case "menu.multiplayer" -> "multiplayer";
            case "menu.options" -> "options";
            case "icon/language" -> "language";
            case "icon/accessibility" -> "accessibility";
            default -> null;
        };
        if (what == null) return false;
        try {
            return nav.openFromTitle(what);
        } catch (RuntimeException | LinkageError e) {
            broke(e);
            return false;
        }
    }

    /** One picture of the open menu, or null when it could not be drawn. The mouse in the window's own units. spin: where the title's panorama is, bar: how far the loading is. */
    public NavGui draw(int width, int height, int windowWidth, int windowHeight, double x, double y, float spin, float bar) {
        Instant.spin = spin;
        Instant.bar = bar;
        try {
            nav.render(0, width, height, windowWidth, windowHeight, x, y, -spin, bar);
            return nav.gui;
        } catch (RuntimeException | LinkageError e) {
            broke(e);
            return null;
        }
    }

    // ---- input

    public void cursor(double x, double y, int windowWidth, int windowHeight) {
        safely(() -> nav.cursor(x, y, windowWidth, windowHeight));
    }

    /** button as the window system counts: 1 left, 2 middle, 3 right. */
    public void button(int button, boolean down) {
        safely(() -> nav.button(button == 1 ? 0 : button == 3 ? 1 : button == 2 ? 2 : button - 1, down));
    }

    public void scroll(double lines) {
        safely(() -> nav.scroll(lines));
    }

    /** A key by its place on the keyboard as the window system names it. */
    public void key(int place) {
        int key = switch (place) {
            case 41 -> 256;       // escape
            case 40 -> 257;       // enter
            case 88 -> 335;       // enter of the number block
            case 42 -> 259;       // backspace
            case 81 -> 264;       // down
            case 82 -> 265;       // up
            default -> 0;
        };
        if (key != 0) safely(() -> nav.key(key, 0));
    }

    public void text(String s) {
        safely(() -> s.codePoints().forEach(nav::chr));
    }

    /** Whether a text field has the keyboard. */
    public boolean typing() {
        synchronized (nav) {
            Nav.Screen s = nav.stack.peek();
            if (s != null) for (NavUi.W w : s.widgets) if (w instanceof NavUi.EditBox e && e.focused) return true;
            return false;
        }
    }

    /** Whether the mouse is on something to press. */
    public boolean pointing() {
        synchronized (nav) {
            Nav.Screen s = nav.stack.peek();
            if (s == null) return false;
            boolean[] on = {false};
            for (NavUi.W w : s.widgets) {
                if (w instanceof NavUi.ListW<?> l) {
                    if (l.over(nav.mx, nav.my)) for (NavUi.Entry e : l.entries) e.widgets(c -> on[0] |= press(c));
                } else on[0] |= press(w);
            }
            return on[0];
        }
    }

    private boolean press(NavUi.W w) {
        return (w instanceof NavUi.Button || w instanceof NavUi.Slider) && w.active && w.over(nav.mx, nav.my);
    }

    // ---- full screen

    /** What was switched and not done yet; asking takes it. */
    public static Boolean wish(String key) {
        return Instant.WISHES.isEmpty() ? null : Instant.WISHES.remove(key);
    }

    /** What the window is by now. write: the game has not read options.txt yet and shall find it there. */
    public void follow(boolean full, boolean write) {
        nav.opts.follow("fullscreen", Boolean.toString(full), write);
    }

    /** The same without any menus. */
    public static void write(Path game, boolean full) {
        try {
            NavOptions.load(game).follow("fullscreen", Boolean.toString(full), true);
        } catch (RuntimeException e) {
            Instant.log("options.txt: " + e);
        }
    }

    // ---- what the title follows

    public int scale(int width, int height) {
        return nav.guiScale(width, height);
    }

    public String language() {
        return nav.opts.get("lang", "en_us");
    }

    // ---- the end

    /** For the real screens; null when nothing was opened or changed. */
    public Instant.NavHandOver done() {
        synchronized (nav) {
            boolean queued = nav.queuedAction != null;
            String path = queued ? nav.queuedPath : nav.path();
            Map<String, String> options = nav.changedOptions();
            if (path.isEmpty() && options.isEmpty() && nav.videoEdits.isEmpty() && !queued) return null;
            return new Instant.NavHandOver(path, options, queued ? nav.queuedSelect : nav.currentSelection(), nav.queuedAction, nav.queuedArg, nav.queuedClick, nav.videoView(), Map.copyOf(nav.videoEdits));
        }
    }

    /** Everything that is open and changed, in types of Java alone: on NeoForge the copy of these classes among the game's goes on from it. */
    public Object[] state() {
        synchronized (nav) {
            VideoTabs.View v = nav.videoView();
            Nav.Screen top = nav.stack.peek();
            return new Object[]{nav.queuedAction != null ? nav.queuedPath : nav.path(), new HashMap<>(nav.changedOptions()), new HashMap<>(nav.videoEdits),
                    nav.queuedAction != null ? nav.queuedSelect : nav.currentSelection(), nav.queuedAction, nav.queuedArg, nav.queuedClick, top instanceof Nav.Wait w ? w.what : "",
                    v == null ? null : new Object[]{v.tab(), v.query(), v.groups(), v.scroll(), v.focus()}, top == null ? null : written(top)};
        }
    }

    /** What was typed, which field has the keyboard and how far each list is scrolled, by the place among the screen's parts. */
    private static Object[] written(Nav.Screen s) {
        Object[] out = new Object[s.widgets.size()];
        for (int i = 0; i < out.length; i++) {
            NavUi.W w = s.widgets.get(i);
            out[i] = w instanceof NavUi.EditBox e ? new Object[]{e.text.toString(), e.focused} : w instanceof NavUi.ListW<?> l ? (Object) l.scroll : null;
        }
        return out;
    }

    private static void write(Nav.Screen s, Object[] was) {
        if (!s.laid || was.length != s.widgets.size()) return;
        for (int i = 0; i < was.length; i++) if (s.widgets.get(i) instanceof NavUi.EditBox e && was[i] instanceof Object[] o) {
            e.focused = (Boolean) o[1];
            if (e.text.toString().contentEquals((String) o[0])) continue;
            e.text.setLength(0);
            e.text.append((String) o[0]);
            if (e.changed != null) e.changed.run();
        }
        for (int i = 0; i < was.length && i < s.widgets.size(); i++) if (s.widgets.get(i) instanceof NavUi.ListW<?> l && was[i] instanceof Number n) l.setScroll(n.doubleValue());
    }

    @SuppressWarnings("unchecked")
    public void restore(Object[] s) {
        synchronized (nav) {
            restored = true;
            nav.opts.changed.putAll((Map<String, String>) s[1]);
            ((Map<String, String>) s[1]).forEach(nav.opts::set);
            nav.videoEdits.putAll((Map<String, String>) s[2]);
            String select = (String) s[3];
            for (String id : ((String) s[0]).split("/")) {
                if (id.isEmpty()) continue;
                Nav.Screen n = switch (id) {
                    case "onboarding" -> new Nav.Onboarding(nav);
                    case "options" -> new Nav.OptionsMain(nav);
                    case "singleplayer" -> new Nav.Worlds(nav);
                    case "multiplayer" -> new Nav.Servers(nav);
                    case "safety" -> new Nav.Safety(nav);
                    case "direct" -> new Nav.Direct(nav);
                    default -> Nav.sub(nav, id);
                };
                if (n instanceof Nav.Worlds w && select != null && select.startsWith("world:")) w.selectedId = select.substring(6);
                if (n instanceof NavVideo v && s[8] instanceof Object[] o) v.go((Integer) o[0], (Integer) o[2]);
                nav.push(n);
            }
            if (s[9] instanceof Object[] was && nav.stack.peek() instanceof Nav.Screen top) write(top, was);
            if (s[4] != null) nav.queue((String) s[4], (String) s[5], select, (String) s[6], (String) s[7]);
        }
    }
}
