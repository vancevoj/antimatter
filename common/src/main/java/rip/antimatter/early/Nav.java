package rip.antimatter.early;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import static rip.antimatter.early.NavUi.*;

/**
 * Real menu navigation before the game has loaded (feature line {@code boot.instantNav}): from the early title screen
 * the player can open Options (with Video, Music and Sounds, Controls, Mouse and Language working on options.txt),
 * Singleplayer (the world list from saves/) and Multiplayer (the server list from servers.dat, pinged), go back and
 * quit. What needs the loaded game (playing a world, creating one, joining a server, screens not drawn early) is
 * queued: a waiting screen with the still-loading bar, and at the hand-over the game opens the same screen with the
 * same selection through its real screens and presses the real button. Options changed early are applied then through
 * the game's own option objects, as if changed in game.
 *
 * <p>The title screen itself (vanilla-style, a recording, or a FancyMenu scene from feat/instant-fancy) stays a
 * {@link Scene}; its buttons reach this class through {@link #action(Scene.Widget)} ("singleplayer", "multiplayer",
 * "options", "language", others queued). Everything here runs on the thread that draws the early window, under this
 * object's lock; any failure turns the feature off and the early window falls back to the picture with queued clicks.
 */
public final class Nav {
    final VanillaTitle vt;
    final NavOptions opts;
    final Path gameDir;
    private NavGui gui;
    private final Deque<Screen> stack = new ArrayDeque<>();
    private int lastW, lastH, lastScale;
    private String lastLang;
    double mx = -1, my = -1;
    private final boolean[] down = new boolean[8];

    /** What runs at the hand-over: the screen path to open, a selection to restore, a real button to press. */
    String queuedPath, queuedSelect, queuedClick, queuedAction, queuedArg;
    final Map<String, String> videoEdits = new LinkedHashMap<>();
    /** The settings of a preset when it was chosen, or when Video Settings was first looked at: what differs from it is the player's change. */
    private Map<String, String> goalBase;

    /** What the player has locked for Best Graphics, by name: as it was saved, and as it was changed here. */
    private java.util.Set<String> locks;

    boolean locked(String key) {
        return locks().contains(key);
    }

    java.util.Set<String> locks() {
        if (locks == null) {
            locks = new java.util.TreeSet<>(Goal.values(saved.getProperty(Goal.LOCKS_KEY, "")).keySet());
            String limit = saved.getProperty(Goal.LIMIT_KEY, Goal.UNLIMITED);
            if (!limit.equals(Goal.UNLIMITED)) locks.add(Goal.LIMIT);
        }
        return locks;
    }

    /** The game does it as soon as it is there, with the values from here. */
    void lock(String key, boolean on) {
        if (!(on ? locks().add(key) : locks().remove(key)) && !on) return;
        note(Goal.LOCK_KEY, key, on);
        note(Goal.UNLOCK_KEY, key, !on);
    }

    private void note(String list, String key, boolean in) {
        var all = new java.util.TreeSet<>(java.util.List.of(videoEdits.getOrDefault(list, "").split(",")));
        all.remove("");
        if (in) all.add(key);
        else all.remove(key);
        if (all.isEmpty()) videoEdits.remove(list);
        else videoEdits.put(list, String.join(",", all));
    }

    /** The preset whose button is lit. A setting of it that was changed since makes it Custom, with a note for the game: the preset first, then only these changes. Best Graphics locks it instead. */
    String goal() {
        String g = videoEdits.getOrDefault(Goal.KEY, saved.getProperty(Goal.KEY, Goal.NONE)), from = videoEdits.get(Goal.FROM_KEY);
        if (!Presets.preset(g) && from == null) return g.equals(Goal.NONE) && saved.isEmpty() ? Goal.DEFAULT : g;
        Map<String, String> now = new TreeMap<>();
        for (String k : Goal.OWNED) now.put(k, videoEdits.getOrDefault(k, saved.getProperty(k, "")) + " " + opts.get(k, ""));
        boolean graphics = g.equals(Goal.GRAPHICS) && from == null;
        for (String k : List.of(Goal.LAND_DISTANCE, Goal.LAND_DETAIL)) if (graphics) now.put(k, videoEdits.getOrDefault(k, saved.getProperty(k, "")));
        if (goalBase == null) goalBase = now;
        var after = now.keySet().stream().filter(k -> !now.get(k).equals(goalBase.getOrDefault(k, now.get(k)))).toList();
        if (after.isEmpty()) return g;
        if (graphics) {
            for (String k : after) {
                String s = k.equals(HardwareDefaults.SCALE_MODE_KEY) ? HardwareDefaults.SCALE_KEY : k;
                if (Goal.lockable(s)) lock(s, !(Goal.land(s) && Goal.auto(now.get(s))));
            }
            goalBase = now;
            return g;
        }
        if (from == null) videoEdits.put(Goal.FROM_KEY, g);
        videoEdits.put(Goal.AFTER_KEY, String.join(",", after));
        videoEdits.put(Goal.KEY, Goal.CUSTOM);
        return Goal.CUSTOM;
    }

    /** A click on one of the four. The game does the rest as soon as it is there: only then it is known what this computer has. */
    void goal(String goal) {
        if (goal.equals(goal())) return;
        videoEdits.put(Goal.KEY, goal);
        videoEdits.remove(Goal.FROM_KEY);
        videoEdits.remove(Goal.AFTER_KEY);
        goalBase = null;
        goal();
    }

    VideoTabs.View videoView() {
        goal(); // whatever was changed last counts too
        for (Screen s : stack) if (s instanceof NavVideo video) return video.view();
        return null;
    }

    final Map<String, String> selections = new LinkedHashMap<>();

    Nav(VanillaTitle vt, Path gameDir) {
        this.vt = vt;
        this.gameDir = gameDir;
        this.opts = NavOptions.load(gameDir);
        try (var r = java.nio.file.Files.newBufferedReader(gameDir.resolve("config").resolve("antimatter.properties"))) {
            saved.load(r);
        } catch (java.io.IOException | IllegalArgumentException none) {
            // as it comes
        }
        Tint.saved(saved.getProperty(Tint.KEY));
        String lang = opts.get("lang", "en_us");
        lastLang = lang;
        if (!lang.equals("en_us")) {
            vt.setLanguage(lang);
        }
    }

    // ---------------------------------------------------------------- state for the hand-over

    synchronized boolean active() {
        return !stack.isEmpty();
    }

    /** The open screens from the title down, like "options/video" (empty on the title). */
    synchronized String path() {
        List<String> ids = new ArrayList<>();
        stack.descendingIterator().forEachRemaining(s -> ids.add(s.id));
        return String.join("/", ids);
    }

    synchronized Map<String, String> changedOptions() {
        return opts.changes();
    }

    /** The open screen's selection ("world:id", "server:ip", a language code), for the real screen to show it too. */
    synchronized String currentSelection() {
        Screen s = stack.peek();
        return s == null ? null : s.selection();
    }

    /** A title button: what it opens early, or null when it only queues (Realms, Mods, Accessibility...). */
    static String action(Scene.Widget w, VanillaTitle t) {
        if (w.quit) {
            return "quit";
        }
        if (w.action != null) {
            return w.action;
        }
        String l = w.label == null ? "" : w.label;
        if (l.equals(t.tr("menu.singleplayer", "Singleplayer"))) {
            return "singleplayer";
        }
        if (l.equals(t.tr("menu.multiplayer", "Multiplayer"))) {
            return "multiplayer";
        }
        if (l.equals(t.tr("menu.options", "Options..."))) {
            return "options";
        }
        if (l.equals(t.tr("options.language", "Language...")) || l.equals(t.tr("narrator.button.language", "Language"))) {
            return "language";
        }
        if (l.equals(t.tr("options.accessibility", "Accessibility Settings...")) || l.equals(t.tr("narrator.button.accessibility", "Accessibility"))) {
            return "accessibility";
        }
        return null;
    }

    synchronized boolean openFromTitle(String action) {
        Screen s = switch (action) {
            case "singleplayer" -> new Worlds(this);
            case "multiplayer" -> "true".equals(opts.get("skipMultiplayerWarning", "false")) ? new Servers(this) : new Safety(this);
            case "options" -> new OptionsMain(this);
            case "language" -> new Language(this);
            case "accessibility" -> sub(this, "accessibility");
            default -> null;
        };
        if (s == null) {
            return false;
        }
        push(s);
        return true;
    }

    private final List<String> visited = new ArrayList<>();

    /**
     * Whether the game's narrator will be there (text2speech): always on Windows and macOS; on Linux when the flite
     * library it loads (with its cmu_us_kal16 voice) is installed. Decides the onboarding screen's narrator button.
     */
    static boolean narratorAvailable() {
        Boolean a = narrator;
        if (a == null) {
            String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
            if (os.contains("win") || os.contains("mac")) {
                a = true;
            } else {
                a = false;
                List<String> dirs = new ArrayList<>(List.of("/usr/lib/x86_64-linux-gnu", "/usr/lib/aarch64-linux-gnu", "/usr/lib64", "/usr/lib",
                        "/lib/x86_64-linux-gnu", "/lib64", "/lib", "/usr/local/lib"));
                for (String prop : new String[]{System.getenv("LD_LIBRARY_PATH"), System.getProperty("jna.library.path"),
                        System.getProperty("java.library.path")}) {
                    if (prop != null) {
                        dirs.addAll(List.of(prop.split(java.io.File.pathSeparator)));
                    }
                }
                boolean flite = false, voice = false;
                for (String d : dirs) {
                    String[] names = d.isEmpty() ? null : new java.io.File(d).list();
                    for (String n : names == null ? new String[0] : names) {
                        flite |= n.startsWith("libflite.so");
                        voice |= n.startsWith("libflite_cmu_us_kal16.so");
                    }
                }
                a = flite && voice;
            }
            narrator = a;
        }
        return a;
    }

    private static volatile Boolean narrator;

    /** True once the player finished the early onboarding screen (Continue or Escape). */
    volatile boolean onboardingFinished;

    /** On a first launch: the accessibility onboarding screen before the title, as the game shows it. */
    synchronized void pushOnboarding() {
        push(new Onboarding(this));
    }

    void push(Screen s) {
        stack.push(s);
        Instant.pausePanorama(s instanceof Onboarding);
        if (lastW > 0) {
            s.layout(lastW, lastH);
        }
        Instant.log("early menu: " + path());
        if (!visited.contains(path())) {
            visited.add(path());
        }
        Instant.navNote("screens " + String.join(", ", visited) + (opts.changes().isEmpty() ? "" : "; options changed " + opts.changes().keySet())
                + (queuedAction != null ? "; queued " + queuedAction : ""));
    }

    void back() {
        if (!stack.isEmpty()) {
            stack.pop().closed();
        }
        Instant.pausePanorama(stack.peek() instanceof Onboarding);
        Instant.log("early menu: " + (stack.isEmpty() ? "title" : path()));
    }

    /** Queues something only the loaded game can do; the wait screen shows until the hand-over runs it. */
    void queue(String action, String arg, String select, String click, String waitTitle) {
        queuedPath = path();
        queuedAction = action;
        queuedArg = arg;
        queuedSelect = select;
        queuedClick = click;
        Instant.log("early menu: queued " + action + (click != null ? " '" + click + "'" : "") + " on " + queuedPath + ", runs when the game is ready");
        push(new Wait(this, waitTitle));
    }

    void unqueue() {
        queuedPath = queuedAction = queuedArg = queuedSelect = queuedClick = null;
    }

    // ---------------------------------------------------------------- drawing

    /** GUI scale like Window.calculateScale for this framebuffer and the (maybe just changed) option. */
    int guiScale(int fbW, int fbH) {
        int opt;
        try {
            opt = Integer.parseInt(opts.get("guiScale", "0"));
        } catch (NumberFormatException e) {
            opt = 0;
        }
        boolean unicode = "true".equals(opts.get("forceUnicodeFont", "false"));
        int scale = 1;
        while (scale != opt && scale < fbW && scale < fbH && fbW / (scale + 1) >= 320 && fbH / (scale + 1) >= 240) {
            scale++;
        }
        if (unicode && scale % 2 != 0) {
            scale++;
        }
        return scale;
    }

    int maxScale() {
        int fbW = lastW * lastScale, fbH = lastH * lastScale;
        int scale = 1;
        while (scale < fbW && scale < fbH && fbW / (scale + 1) >= 320 && fbH / (scale + 1) >= 240) {
            scale++;
        }
        return scale;
    }

    int blur() {
        try {
            String key = "menuBackgroundBlurriness";
            return Math.max(0, Math.min(10, Integer.parseInt(videoEdits.getOrDefault(key, saved.getProperty(key, "5")))));
        } catch (NumberFormatException e) {
            return 5;
        }
    }

    /** Draws the open screen into {@code fbo}; the cursor in window pixels of a {@code winW} x {@code winH} window. */
    synchronized void render(int fbo, int fbW, int fbH, int winW, int winH, double cx, double cy, float yaw, float bar) {
        Screen s = stack.peek();
        if (s == null) {
            return;
        }
        if (gui == null) {
            gui = NavGui.create(vt);
        }
        int scale = guiScale(fbW, fbH);
        int gw = (int) Math.ceil((double) fbW / scale), gh = (int) Math.ceil((double) fbH / scale);
        String lang = opts.get("lang", "en_us");
        if (!lang.equals(lastLang)) {
            vt.setLanguage(lang);
            lastLang = lang;
            lastW = -1;
        }
        if (gw != lastW || gh != lastH || scale != lastScale) {
            lastW = gw;
            lastH = gh;
            lastScale = scale;
            for (Screen x : stack) {
                x.layout(gw, gh);
            }
        }
        double nmx = winW > 0 ? cx * gw / winW : -1, nmy = winH > 0 ? cy * gh / winH : -1;
        if (nmx != mx || nmy != my) {
            double dx = nmx - mx, dy = nmy - my;
            mx = nmx;
            my = nmy;
            for (int b = 0; b < down.length; b++) {
                if (down[b]) {
                    s.drag(mx, my, b, dx, dy);
                }
            }
        }
        gui.begin(fbo, fbW, fbH, scale, themed(s));
        // No bar along the bottom (Vance): only the wait screen of a queued Play or Join says the game still loads.
        s.render(gui, (int) mx, (int) my);
        if (s instanceof NavVideo) {
            String name;
            try {
                name = rip.antimatter.client.VersionLine.own();
            } catch (RuntimeException | LinkageError beforeMods) {
                name = "Antimatter";
            }
            gui.light.text(name, 4, gh - 9, .75f, 0xFF808080);
        }
        gui.end();
    }

    private final java.util.Properties saved = new java.util.Properties();

    /** Antimatter's own look: on the video screen unless the player switched it off, on all others when it is wanted there. */
    private boolean themed(Screen s) {
        boolean video = s instanceof NavVideo;
        String key = video ? "theme.settings" : "theme.game";
        return Boolean.parseBoolean(videoEdits.getOrDefault(key, saved.getProperty(key, String.valueOf(video))));
    }

    /** Half of one GUI pixel, never under one window pixel (the loading bars' thickness). */
    static float halfBand(int scale) {
        return (float) (Math.max(1, Math.round(scale / 2.0)) / (double) scale);
    }

    /** The queued-click marker: a short white segment sweeping along the inside bottom edge of a button. */
    static void queuedMarker(NavGui g, int x, int y, int w, int h) {
        double phase = ((System.nanoTime() / 1_000_000L) % 900L) / 900.0;
        int inner = Math.max(4, w - 4);
        int seg = Math.max(2, inner / 3);
        int x0 = x + 2 + (int) Math.round((inner + seg) * phase) - seg;
        int x1 = Math.min(x + 2 + inner, x0 + seg);
        x0 = Math.max(x + 2, x0);
        if (x1 > x0) {
            float hb = halfBand(g.scale);
            float top = y + h - 3 + (1 - hb) / 2;
            g.blit("antimatter:white", x0, top, x1, top + hb, 0, 0, 1, 1, Tint.light(0xE6FFFFFF));
        }
    }

    // ---------------------------------------------------------------- input (GLFW codes)

    /**
     * The cursor at the moment of an event (window pixels): on a slow software renderer a frame can take most of a
     * second, so the position from the last frame may be stale when the click arrives.
     */
    synchronized void cursor(double cx, double cy, int winW, int winH) {
        if (winW > 0 && winH > 0 && lastW > 0) {
            double nmx = cx * lastW / winW, nmy = cy * lastH / winH;
            Screen s = front();
            if (s != null && (nmx != mx || nmy != my)) {
                double dx = nmx - mx, dy = nmy - my;
                mx = nmx;
                my = nmy;
                for (int b = 0; b < down.length; b++) {
                    if (down[b]) {
                        s.drag(mx, my, b, dx, dy);
                    }
                }
            }
        }
    }

    /**
     * The open screen, laid out: a click can arrive between two pictures, before a screen that has just opened was
     * drawn for the first time. Null when nothing is open, or before the size of the window is known.
     */
    private Screen front() {
        Screen s = stack.peek();
        if (s != null && !s.laid) {
            if (lastW <= 0) {
                return null;
            }
            s.layout(lastW, lastH);
        }
        return s;
    }

    /** The window's size before the first picture, so that a menu takes clicks from the moment it opens. */
    synchronized void size(int fbW, int fbH) {
        if (lastW > 0 || fbW <= 0 || fbH <= 0) {
            return;
        }
        lastScale = guiScale(fbW, fbH);
        lastW = (int) Math.ceil((double) fbW / lastScale);
        lastH = (int) Math.ceil((double) fbH / lastScale);
        lastLang = opts.get("lang", "en_us");
        vt.setLanguage(lastLang);
    }

    synchronized void button(int button, boolean press) {
        Screen s = front();
        if (s == null || button < 0 || button >= down.length) {
            return;
        }
        down[button] = press;
        if (press) {
            s.click(mx, my, button);
        } else {
            s.release(mx, my, button);
        }
    }

    synchronized void scroll(double dy) {
        Screen s = front();
        if (s != null) {
            s.scroll(mx, my, dy);
        }
    }

    synchronized void key(int key, int mods) {
        Screen s = front();
        if (s != null) {
            s.key(key, mods);
        }
    }

    synchronized void chr(int cp) {
        Screen s = front();
        if (s != null) {
            s.chr(cp);
        }
    }

    synchronized void delete() {
        if (gui != null) {
            gui.delete();
            gui = null;
        }
    }

    // ---------------------------------------------------------------- screens

    abstract static class Screen {
        final Nav nav;
        final String id;
        int width, height;
        final List<W> widgets = new ArrayList<>();

        Screen(Nav nav, String id) {
            this.nav = nav;
            this.id = id;
        }

        /** Whether it has its widgets already. */
        boolean laid;

        final void layout(int w, int h) {
            width = w;
            height = h;
            widgets.clear();
            init();
            laid = true;
        }

        abstract void init();

        /** A translated string as the game shows it (a translatable component: %% becomes %). */
        String t(String key) {
            return nav.vt.fmt(key);
        }

        NavFont font() {
            return nav.gui != null ? nav.gui.font : NavFont.load(nav.vt);
        }

        Button button(String key, int w, Runnable r) {
            return new Button(() -> t(key), w, b -> r.run());
        }

        /** A button whose screen is not drawn early: it opens with the real game, through the real screen. */
        Button later(String key, int w) {
            Button b = new Button(() -> t(key), w, null);
            b.press = x -> {
                x.queuedMark = true;
                nav.queue("click", null, selection(), key, t(key));
            };
            return b;
        }

        /**
         * A widget of the real screen the early side has no working copy of (a mod's, or Antimatter's own option): drawn
         * as it looked when recorded (its text in the early language when that has the key); a click queues it, and it
         * runs on the real widget when the game is ready.
         */
        W foreign(NavScreens.Item it) {
            Supplier<String> label = () -> nav.vt.has(it.key()) ? t(it.key()) : it.text();
            if (it.kind().equals("label")) {
                return new Label(font(), label, WHITE);
            }
            if (it.kind().equals("slider")) {
                Slider s = new Slider(it.w(), it::value, v -> { }, label) {
                    @Override
                    boolean click(double mx, double my, int button) {
                        if (button == 0 && active && over(mx, my)) {
                            Instant.click();
                            nav.queue("click", null, selection(), it.key(), label.get());
                            return true;
                        }
                        return false;
                    }
                };
                s.active = it.active();
                return s;
            }
            Button b = new Button(label, it.w(), null);
            b.press = x -> {
                x.queuedMark = true;
                nav.queue("click", null, selection(), it.key(), label.get());
            };
            b.active = it.active();
            return b;
        }

        String selection() {
            return null;
        }

        void render(NavGui g, int mx, int my) {
            g.background(-Instant.spin(), nav.blur());
            if (g.glowing()) {
                Glow.frame(mx, my, true);
                Glow.room(g.light, width, height);
            }
            for (W w : widgets) {
                w.render(g, mx, my);
            }
        }

        void click(double mx, double my, int b) {
            for (W w : new ArrayList<>(widgets)) {
                if (w.click(mx, my, b)) {
                    return;
                }
            }
        }

        void release(double mx, double my, int b) {
            for (W w : widgets) {
                w.release(mx, my, b);
            }
        }

        void drag(double mx, double my, int b, double dx, double dy) {
            for (W w : widgets) {
                if (w.drag(mx, my, b, dx, dy)) {
                    return;
                }
            }
        }

        void scroll(double mx, double my, double dy) {
            for (W w : widgets) {
                if (w.scroll(mx, my, dy)) {
                    return;
                }
            }
        }

        void key(int key, int mods) {
            for (W w : widgets) {
                if (w.key(key, mods)) {
                    return;
                }
            }
            if (key == 256) { // escape
                close();
            }
        }

        void chr(int cp) {
            for (W w : widgets) {
                if (w.chr(cp)) {
                    return;
                }
            }
        }

        void close() {
            nav.back();
        }

        void closed() {
        }
    }

    // ---------------------------------------------------------------- options

    W optionWidget(NavOptions.Opt o, int w) {
        if (o.key.equals("menuBackgroundBlurriness")) {
            Slider control = new Slider(w, () -> blur() / 10.0,
                    v -> videoEdits.put(o.key, Long.toString(Math.round(v * 10))),
                    () -> NavOptions.GENERIC_OR_OFF.text(vt, vt.tr(o.caption, "Menu Background Blur"), o, Integer.toString(blur())));
            control.key = o.key;
            return control;
        }
        if (o instanceof NavOptions.Slide sl) {
            Slider slider = new Slider(w, () -> sl.toSlider(sl.stored(opts)), v -> opts.set(sl.key, sl.fromSlider(v)), () -> sl.text(vt, opts));
            slider.key = sl.key;
            return slider;
        }
        NavOptions.Cycle c = (NavOptions.Cycle) o;
        Button button = new Button(() -> c.text(vt, opts), w, b -> c.next(opts, false));
        button.key = c.key;
        button.count = c.values.length;
        button.index = () -> Math.max(0, List.of(c.values).indexOf(c.stored(opts)));
        return button;
    }

    /** OptionsScreen: title, FOV and Online, the grid of sub-screens, Done. */
    static final class OptionsMain extends Screen {
        Button telemetrySlot(int width, NavScreens rec) {
            return later(NavVideo.packs(nav, rec) ? "Shader Packs..." : "options.telemetry", width);
        }

        OptionsMain(Nav nav) {
            super(nav, "options");
        }

        @Override
        void init() {
            NavScreens rec = NavScreens.get();
            if (rec != null && rec.optionsPlaceable(width, height)) {
                // The real screen as the game built it last time, mods' rows in, placed for this window by the anchors.
                for (NavScreens.Item it : rec.options) {
                    W w = switch (it.key()) {
                        case "option:options.fov" -> nav.optionWidget(NavOptions.fov(), it.w());
                        case "options.telemetry", "Shader Packs..." -> telemetrySlot(it.w(), rec);
                        case "options.online" -> button("options.online", it.w(), () -> nav.push(sub(nav, "online")));
                        case "gui.done" -> button("gui.done", it.w(), this::close);
                        case "options.title" -> new Label(font(), () -> t("options.title"), WHITE);
                        default -> {
                            String sub = SUBS.get(it.key());
                            yield sub != null ? button(it.key(), it.w(), () -> nav.push(sub(nav, sub))) : foreign(it);
                        }
                    };
                    int x = it.xAt(width, rec.guiW), y = it.yAt(height, rec.guiH);
                    if (w instanceof Label l) {
                        x += (it.w() - l.font.width(l.text.get())) / 2; // centred like the real StringWidget's text
                    } else {
                        w.w = it.w();
                        w.h = it.h();
                    }
                    w.x = x;
                    w.y = y;
                    widgets.add(w);
                }
                return;
            }
            int cx = width / 2, y = height / 6 - 12;
            Label heading = new Label(font(), () -> t("options.title"), WHITE);
            heading.x = cx - heading.w / 2;
            heading.y = 15;
            widgets.add(heading);
            W fov = nav.optionWidget(NavOptions.fov(), 150);
            fov.x = cx - 155;
            fov.y = y;
            widgets.add(fov);
            widgets.add(button("options.online", 150, () -> nav.push(sub(nav, "online"))).bounds(cx + 5, y, 150, 20));
            String[][] items = {{"options.skinCustomisation", "skin"}, {"options.sounds", "sound"}, {"options.video", "video"},
                    {"options.controls", "controls"}, {"options.language", "language"}, {"options.chat", "chat"},
                    {"options.resourcepack", null}, {"options.accessibility", "accessibility"}, {"options.telemetry", null},
                    {"options.credits_and_attribution", null}};
            for (int i = 0; i < items.length; i++) {
                String[] it = items[i];
                W b = it[0].equals("options.telemetry") ? telemetrySlot(150, rec) :
                        it[1] == null ? later(it[0], 150) : button(it[0], 150, () -> nav.push(sub(nav, it[1])));
                b.x = cx - 155 + (i % 2) * 160;
                b.y = y + 54 + (i / 2) * 24;
                widgets.add(b);
            }
            widgets.add(button("gui.done", 200, this::close).bounds(cx - 100, y + 180, 200, 20));
        }
    }

    /** The Options screen's buttons that open an early sub-screen (the others open with the real game). */
    static final Map<String, String> SUBS = Map.of("options.skinCustomisation", "skin", "options.sounds", "sound",
            "options.video", "video", "options.controls", "controls", "options.language", "language", "options.chat", "chat",
            "options.accessibility", "accessibility");

    static Screen sub(Nav nav, String id) {
        return switch (id) {
            case "video" -> new NavVideo(nav, NavScreens.get());
            case "sound" -> new OptionList(nav, "sound", "options.sounds.title", l -> {
                l.big(nav.optionWidget(NavOptions.sound("master"), 310));
                List<NavOptions.Opt> rest = new ArrayList<>();
                for (int i = 1; i < NavOptions.SOUNDS.length; i++) {
                    rest.add(NavOptions.sound(NavOptions.SOUNDS[i]));
                }
                l.small(rest);
                l.big(nav.optionWidget(new NavOptions.Cycle("soundDevice", "options.audioDevice", "\"\"", new String[]{""},
                        (t, c, o, v) -> NavOptions.generic(t, c, t.tr("options.audioDevice.default"))), 310));
                l.small(NavOptions.soundButtons());
            });
            case "controls" -> new OptionList(nav, "controls", "controls.title", l -> {
                l.row(l.screen.button("options.mouse_settings", 150, () -> nav.push(sub(nav, "mouse"))), l.screen.later("controls.keybinds", 150));
                l.small(NavOptions.controls());
            });
            case "mouse" -> new OptionList(nav, "mouse", "options.mouse_settings.title", l -> l.small(NavOptions.mouse(true)));
            case "skin" -> new OptionList(nav, "skin", "options.skinCustomisation.title", l -> {
                l.small(NavOptions.skin());
                l.big(l.screen.later("Antimatter Capes...", 310));
            });
            case "chat" -> new OptionList(nav, "chat", "options.chat.title", l -> l.small(NavOptions.chat()));
            case "accessibility" -> {
                OptionList a = new OptionList(nav, "accessibility", "options.accessibility.title", l -> l.small(NavOptions.accessibility()));
                a.guideFooter = true;
                yield a;
            }
            case "online" -> new OptionList(nav, "online", "options.online.title", l -> l.small(List.of(
                    NavOptions.bool("realmsNotifications", "options.realmsNotifications", true),
                    NavOptions.bool("allowServerListing", "options.allowServerListing", true))));
            case "language" -> new Language(nav);
            default -> throw new IllegalArgumentException(id);
        };
    }

    /**
     * AccessibilityOnboardingScreen: a header of 90 for the logo, then centred in a column (padding 4): the welcome text
     * in its bordered box (padding 8), the narrator button (active and focused when the system has a narrator), the
     * Accessibility Settings and Language buttons with their icons; Continue in a footer of 33. The panorama stands
     * still under it (the game draws it with no time passing). Continue or Escape: finished, the title comes next.
     */
    static final class Onboarding extends Screen {
        Onboarding(Nav nav) {
            super(nav, "onboarding");
        }

        @Override
        void init() {
            HeaderFooter lay = new HeaderFooter(90, 33);
            Grid col = Grid.vertical(0);
            col.defaults.pad(4, 4, 4, 4).align(0.5f, 0f);
            lay.contents.add(col);
            col.add(new TextBox(font(), t("accessibility.onboarding.screen.title"), width - 16)).pad(8, 8, 8, 8);
            Button narr = (Button) nav.optionWidget(NavOptions.narrator(), 150);
            narr.active = narratorAvailable();
            narr.focused = narr.active;
            col.add(narr);
            col.add(new IconTextButton(() -> t("accessibility.onboarding.accessibility.button"), 150, "icon/accessibility",
                    b -> nav.push(sub(nav, "accessibility"))));
            col.add(new IconTextButton(() -> t("options.language"), 150, "icon/language", b -> nav.push(new Language(nav))));
            lay.footer.add(button("gui.continue", 150, this::close));
            lay.arrange(width, height);
            lay.widgets(widgets::add);
        }

        @Override
        void render(NavGui g, int mx, int my) {
            super.render(g, mx, my);
            // LogoRenderer(true).renderLogo(width, 1): over everything, at 30.
            g.blitTex("textures/gui/title/minecraft.png", width / 2 - 128, 30, 0, 0, 256, 44, 256, 64, 0xFFFFFFFF);
            g.blitTex("textures/gui/title/edition.png", width / 2 - 64, 30 + 44 - 7, 0, 0, 128, 14, 128, 16, 0xFFFFFFFF);
        }

        @Override
        void close() {
            nav.onboardingFinished = true;
            Instant.log("early menu: accessibility onboarding finished");
            nav.back();
        }

    }

    /** OptionsSubScreen with an OptionsList: title header, the list (rows of 25), Done. */
    static final class OptionList extends Screen {
        final String titleKey;
        final java.util.function.Consumer<Rows> fill;

        OptionList(Nav nav, String id, String titleKey, java.util.function.Consumer<Rows> fill) {
            super(nav, id);
            this.titleKey = titleKey;
            this.fill = fill;
        }

        final class Rows {
            final OptionList screen = OptionList.this;
            final ListW<OptionRow> list;

            Rows(ListW<OptionRow> list) {
                this.list = list;
            }

            void big(W w) {
                list.entries.add(new OptionRow(width, w, null));
            }

            void row(W a, W b) {
                list.entries.add(new OptionRow(width, a, b));
            }

            void small(List<NavOptions.Opt> opts) {
                for (int i = 0; i < opts.size(); i += 2) {
                    row(nav.optionWidget(opts.get(i), 150), i + 1 < opts.size() ? nav.optionWidget(opts.get(i + 1), 150) : null);
                }
            }
        }

        private ListW<OptionRow> list;
        private double keepScroll;
        boolean guideFooter;

        @Override
        void init() {
            HeaderFooter lay = new HeaderFooter(33, 33);
            lay.header.add(new Label(font(), () -> t(titleKey), WHITE));
            if (guideFooter) {
                Grid row = Grid.horizontal(8);
                row.add(later("options.accessibility.link", 150));
                row.add(button("gui.done", 150, this::close));
                lay.footer.add(row);
            } else {
                lay.footer.add(button("gui.done", 200, this::close));
            }
            lay.arrange(width, height);
            lay.widgets(widgets::add);
            list = new ListW<>(0, 33, width, lay.contentHeight(height), 25, 310);
            list.selectable = false;
            fill.accept(new Rows(list));
            list.setScroll(keepScroll);
            widgets.add(0, list);
        }

        @Override
        void render(NavGui g, int mx, int my) {
            keepScroll = list.scroll;
            super.render(g, mx, my);
        }
    }

    /** LanguageSelectScreen: the language list (rows of 18), the accuracy note, Font Settings and Done. */
    static final class Language extends Screen {
        private ListW<Entry> list;
        private String chosen;

        Language(Nav nav) {
            super(nav, "language");
            chosen = nav.opts.get("lang", "en_us");
        }

        @Override
        void init() {
            HeaderFooter lay = new HeaderFooter(33, 53);
            lay.header.add(new Label(font(), () -> t("options.language.title"), WHITE));
            Grid foot = Grid.vertical(8);
            foot.defaults.align(0.5f, 0f);
            lay.footer.add(foot);
            foot.add(new Label(font(), () -> t("options.languageAccuracyWarning"), 0xBABABA));
            Grid row = Grid.horizontal(8);
            foot.add(row);
            row.add(later("options.font", 150));
            row.add(button("gui.done", 150, this::done));
            lay.arrange(width, height);
            lay.widgets(widgets::add);
            list = new ListW<>(0, 33, width, height - 33 - 53, 18, 270) {
                @Override
                void doubleClicked(Entry e) {
                    done();
                }
            };
            Entry sel = null;
            for (Map.Entry<String, String> l : nav.vt.languages().entrySet()) {
                String code = l.getKey(), name = l.getValue();
                Entry e = new Entry() {
                    @Override
                    void render(NavGui g, int index, int top, int left, int width, int height, int mx, int my, boolean hovered) {
                        g.centered(name, list.w / 2, top + height / 2 - 9 / 2, 0xFFFFFFFF);
                    }

                    @Override
                    boolean click(double mx, double my, int button) {
                        chosen = code;
                        return false;
                    }
                };
                list.entries.add(e);
                if (code.equals(chosen)) {
                    sel = e;
                }
            }
            list.selected = sel;
            if (sel != null) {
                list.centerOn(sel);
            }
            widgets.add(0, list);
        }

        void done() {
            if (!chosen.equals(nav.opts.get("lang", "en_us"))) {
                nav.opts.set("lang", chosen);
            }
            close();
        }

        @Override
        String selection() {
            return chosen;
        }
    }

    // ---------------------------------------------------------------- singleplayer and multiplayer

    /** SelectWorldScreen: search box, the world list from saves/, Play, Create, Edit, Delete, Re-Create, Back. */
    static final class Worlds extends Screen {
        private ListW<Entry> list;
        private EditBox search;
        private List<NavData.World> worlds;
        private Button play, edit, delete, recreate;
        private String selectedId;

        Worlds(Nav nav) {
            super(nav, "singleplayer");
        }

        @Override
        void init() {
            if (worlds == null) {
                worlds = NavData.worlds(nav.gameDir.resolve("saves"));
            }
            String filter = search == null ? "" : search.text.toString();
            search = new EditBox(font(), width / 2 - 100, 22, 200, 20, t("selectWorld.search"));
            search.text.append(filter);
            search.changed = this::fill;
            list = new ListW<>(0, 48, width, height - 112, 36, 270) {
                @Override
                void doubleClicked(Entry e) {
                    Instant.click(); // WorldSelectionList clicks when a double click joins
                    playSelected();
                }
            };
            widgets.add(list);
            play = new Button(() -> t("selectWorld.select"), 150, b -> playSelected()).bounds(width / 2 - 154, height - 52, 150, 20);
            widgets.add(play);
            Button create = new Button(() -> t("selectWorld.create"), 150, b -> {
                b.queuedMark = true;
                nav.queue("click", null, null, "selectWorld.create", t("selectWorld.create"));
            }).bounds(width / 2 + 4, height - 52, 150, 20);
            widgets.add(create);
            edit = laterOnSelected("selectWorld.edit").bounds(width / 2 - 154, height - 28, 72, 20);
            delete = laterOnSelected("selectWorld.delete").bounds(width / 2 - 76, height - 28, 72, 20);
            recreate = laterOnSelected("selectWorld.recreate").bounds(width / 2 + 4, height - 28, 72, 20);
            widgets.add(edit);
            widgets.add(delete);
            widgets.add(recreate);
            widgets.add(button("gui.back", 72, this::close).bounds(width / 2 + 82, height - 28, 72, 20));
            widgets.add(search);
            fill();
        }

        private Button laterOnSelected(String key) {
            return new Button(() -> t(key), 72, b -> {
                if (selectedId != null) {
                    b.queuedMark = true;
                    nav.queue("click", null, "world:" + selectedId, key, t(key));
                }
            });
        }

        private void fill() {
            list.entries.clear();
            String f = search.text.toString().toLowerCase(Locale.ROOT);
            Entry sel = null;
            for (NavData.World w : worlds) {
                if (!f.isEmpty() && !w.name().toLowerCase(Locale.ROOT).contains(f) && !w.id().toLowerCase(Locale.ROOT).contains(f)) {
                    continue;
                }
                Entry e = new WorldEntry(w);
                list.entries.add(e);
                if (w.id().equals(selectedId)) {
                    sel = e;
                }
            }
            list.selected = sel;
            list.setScroll(list.scroll);
            status();
        }

        private void status() {
            boolean on = list.selected != null;
            play.active = on;
            edit.active = on;
            delete.active = on;
            recreate.active = on;
        }

        private void playSelected() {
            if (selectedId == null) {
                return;
            }
            play.queuedMark = true;
            NavData.World w = worlds.stream().filter(x -> x.id().equals(selectedId)).findFirst().orElse(null);
            nav.queue("world", selectedId, "world:" + selectedId, null, w == null ? selectedId : w.name());
        }

        @Override
        String selection() {
            return selectedId == null ? null : "world:" + selectedId;
        }

        @Override
        void click(double mx, double my, int b) {
            search.focused = false;
            super.click(mx, my, b);
            status();
        }

        @Override
        void render(NavGui g, int mx, int my) {
            super.render(g, mx, my);
            g.centered(t("selectWorld.title"), width / 2, 8, 0xFFFFFFFF);
        }

        final class WorldEntry extends Entry {
            final NavData.World w;

            WorldEntry(NavData.World w) {
                this.w = w;
            }

            @Override
            void render(NavGui g, int index, int top, int left, int width, int height, int mx, int my, boolean hovered) {
                String name = w.name().isEmpty() ? t("selectWorld.world") + " " + (index + 1) : w.name();
                String second = w.id() + (w.lastPlayed() > 0 ? " (" + NavData.date(w.lastPlayed()) + ")" : "");
                g.text(name, left + 35, top + 1, 0xFFFFFFFF, false);
                g.text(second, left + 35, top + 12, 0xFF808080, false);
                g.text(NavData.info(nav.vt, w), left + 35, top + 21, 0xFF808080, false);
                String icon = NavData.worldIcon(g, w);
                g.blit(icon, left, top, left + 32, top + 32, 0, 0, 1, 1, 0xFFFFFFFF);
                if (hovered) {
                    g.fill(left, top, left + 32, top + 32, 0xA0909090);
                    boolean onIcon = mx - left < 32;
                    g.sprite(onIcon ? "world_list/join_highlighted" : "world_list/join", left, top, 32, 32);
                }
            }

            @Override
            boolean click(double mx, double my, int button) {
                selectedId = w.id();
                status();
                if (mx - list.rowLeft() <= 32 && mx - list.rowLeft() >= 0) {
                    playSelected();
                    return true;
                }
                return false;
            }
        }
    }

    /** JoinMultiplayerScreen: the server list from servers.dat with pings, and its two rows of buttons. */
    static final class Servers extends Screen {
        private ListW<Entry> list;
        private List<NavData.Server> servers;
        private Button join, edit, delete;
        private int selected = -1;

        Servers(Nav nav) {
            super(nav, "multiplayer");
        }

        @Override
        void init() {
            if (servers == null) {
                servers = NavData.servers(nav.gameDir.resolve("servers.dat"));
                for (NavData.Server s : servers) {
                    NavData.ping(s);
                }
            }
            list = new ListW<>(0, 32, width, height - 64 - 32, 36, 305) {
                @Override
                void doubleClicked(Entry e) {
                    joinSelected();
                }
            };
            for (int i = 0; i < servers.size(); i++) {
                list.entries.add(new ServerEntry(i));
            }
            if (selected >= 0 && selected < list.entries.size()) {
                list.selected = list.entries.get(selected);
            }
            widgets.add(list);
            join = new Button(() -> t("selectServer.select"), 100, b -> joinSelected());
            Button direct = new Button(() -> t("selectServer.direct"), 100, b -> nav.push(new Direct(nav)));
            Button add = later("selectServer.add", 100);
            edit = laterOnSelected("selectServer.edit");
            delete = laterOnSelected("selectServer.delete");
            Button refresh = new Button(() -> t("selectServer.refresh"), 74, b -> {
                for (NavData.Server s : servers) {
                    NavData.ping(s);
                }
            });
            Button back = button("gui.back", 74, this::close);
            Grid col = Grid.vertical(0);
            Spread r1 = new Spread(308, 20);
            r1.add(join);
            r1.add(direct);
            r1.add(add);
            Spread r2 = new Spread(308, 20);
            r2.add(edit);
            r2.add(delete);
            r2.add(refresh);
            r2.add(back);
            col.add(r1);
            col.add(new Spacer(0, 4));
            col.add(r2);
            col.arrange();
            col.setX((width - col.w) / 2);
            col.setY(height - 64 + (64 - col.h) / 2);
            for (W w : new W[]{join, direct, add, edit, delete, refresh, back}) {
                widgets.add(w);
            }
            status();
        }

        private Button laterOnSelected(String key) {
            return new Button(() -> t(key), 74, b -> {
                if (selected >= 0) {
                    b.queuedMark = true;
                    nav.queue("click", null, "server:" + servers.get(selected).ip(), key, t(key));
                }
            });
        }

        private void status() {
            boolean on = selected >= 0;
            join.active = on;
            edit.active = on;
            delete.active = on;
        }

        private void joinSelected() {
            if (selected < 0) {
                return;
            }
            NavData.Server s = servers.get(selected);
            join.queuedMark = true;
            nav.queue("server", s.ip(), "server:" + s.ip(), null, s.name());
        }

        @Override
        String selection() {
            return selected >= 0 ? "server:" + servers.get(selected).ip() : null;
        }

        @Override
        void click(double mx, double my, int b) {
            super.click(mx, my, b);
            selected = list.selected == null ? -1 : list.entries.indexOf(list.selected);
            status();
        }

        @Override
        void render(NavGui g, int mx, int my) {
            super.render(g, mx, my);
            g.centered(t("multiplayer.title"), width / 2, 20, 0xFFFFFFFF);
        }

        final class ServerEntry extends Entry {
            final int i;

            ServerEntry(int i) {
                this.i = i;
            }

            @Override
            void render(NavGui g, int index, int top, int left, int width, int height, int mx, int my, boolean hovered) {
                NavData.Server s = servers.get(i);
                g.text(s.name(), left + 35, top + 1, 0xFFFFFFFF, false);
                List<String> motd = g.font.split(s.motd(nav.vt), width - 32 - 2);
                for (int k = 0; k < Math.min(2, motd.size()); k++) {
                    g.text(motd.get(k), left + 35, top + 12 + 9 * k, 0xFF808080, false);
                }
                String players = s.players();
                if (!players.isEmpty()) {
                    g.text(players, left + width - g.width(players) - 15 - 2, top + 1, 0xFF808080, false);
                }
                g.sprite(s.pingSprite(), left + width - 15, top, 10, 8);
                g.blit(NavData.serverIcon(g, s), left, top, left + 32, top + 32, 0, 0, 1, 1, 0xFFFFFFFF);
                if (hovered) {
                    g.fill(left, top, left + 32, top + 32, 0xA0909090);
                    g.sprite(mx - left < 32 ? "server_list/join_highlighted" : "server_list/join", left, top, 32, 32);
                }
            }

            @Override
            boolean click(double mx, double my, int button) {
                selected = i;
                if (mx - list.rowLeft() <= 32 && mx - list.rowLeft() >= 0) {
                    list.selected = list.entries.get(i);
                    joinSelected();
                    return true;
                }
                return false;
            }
        }
    }

    /** SafetyScreen, the first-time multiplayer warning: title, the boxed message, "do not show again", Proceed and Back. */
    static final class Safety extends Screen {
        private boolean stop;

        Safety(Nav nav) {
            super(nav, "safety");
        }

        @Override
        void init() {
            NavFont f = font();
            Grid col = Grid.vertical(8);
            col.defaults.align(0.5f, 0f);
            col.add(new Label(f, () -> t("multiplayerWarning.header"), WHITE));
            List<String> lines = f.split(t("multiplayerWarning.message"), width - 100);
            int tw = 0;
            for (String l : lines) {
                tw = Math.max(tw, f.width(l));
            }
            int boxW = tw, boxH = lines.size() * 9;
            W text = new W() {
                @Override
                void render(NavGui g, int mx, int my) {
                    int i = x - 12, j = y - 12, k = w + 24, l = h + 24;
                    g.fill(i + 1, j, i + k, j + l, 0xFF000000);
                    g.fill(i, j, i + k, j + 1, 0xFFA0A0A0);
                    g.fill(i, j + l - 1, i + k, j + l, 0xFFA0A0A0);
                    g.fill(i, j, i + 1, j + l, 0xFFA0A0A0);
                    g.fill(i + k - 1, j, i + k, j + l, 0xFFA0A0A0);
                    for (int n = 0; n < lines.size(); n++) {
                        g.text(lines.get(n), x, y + n * 9, 0xFFFFFFFF, true);
                    }
                }
            };
            text.w = boxW;
            text.h = boxH;
            col.add(text).pad(12, 12, 12, 12);
            Grid lower = Grid.vertical(8);
            lower.defaults.align(0.5f, 0f);
            String check = t("multiplayerWarning.check");
            W box = new W() {
                @Override
                void render(NavGui g, int mx, int my) {
                    boolean hov = over(mx, my);
                    g.sprite(stop ? (hov ? "widget/checkbox_selected_highlighted" : "widget/checkbox_selected")
                            : (hov ? "widget/checkbox_highlighted" : "widget/checkbox"), x, y, 17, 17);
                    g.text(check, x + 17 + 4, y + 17 / 2 - 9 / 2, 0xFFE0E0E0, true);
                }

                @Override
                boolean click(double mx, double my, int button) {
                    if (button == 0 && over(mx, my)) {
                        stop = !stop;
                        return true;
                    }
                    return false;
                }
            };
            box.w = 17 + 4 + f.width(check);
            box.h = 17;
            lower.add(box);
            Grid buttons = Grid.horizontal(8);
            buttons.add(button("gui.proceed", 150, this::proceed));
            buttons.add(button("gui.back", 150, this::close));
            lower.add(buttons);
            col.add(lower);
            col.arrange();
            col.setX((width - col.w) / 2);
            col.setY(Math.round((height - col.h) / 2f));
            col.widgets(widgets::add);
        }

        private void proceed() {
            if (stop) {
                nav.opts.set("skipMultiplayerWarning", "true");
            }
            nav.back();
            nav.push(new Servers(nav));
        }
    }

    /** DirectJoinServerScreen: the address field, Join Server and Cancel. */
    static final class Direct extends Screen {
        private EditBox address;

        Direct(Nav nav) {
            super(nav, "direct");
        }

        @Override
        void init() {
            String had = address == null ? nav.opts.get("lastServer", "") : address.text.toString();
            address = new EditBox(font(), width / 2 - 100, 116, 200, 20, "");
            address.text.append(had);
            address.focused = true;
            widgets.add(address);
            widgets.add(new Button(() -> t("selectServer.select"), 200, b -> join()).bounds(width / 2 - 100, height / 4 + 96 + 12, 200, 20));
            widgets.add(button("gui.cancel", 200, this::close).bounds(width / 2 - 100, height / 4 + 120 + 12, 200, 20));
        }

        private void join() {
            String ip = address.text.toString().trim();
            if (!ip.isEmpty()) {
                nav.opts.set("lastServer", ip);
                nav.queue("direct", ip, null, null, ip);
            }
        }

        @Override
        void key(int key, int mods) {
            if (key == 257 || key == 335) { // enter
                join();
                return;
            }
            super.key(key, mods);
        }

        @Override
        void render(NavGui g, int mx, int my) {
            super.render(g, mx, my);
            g.centered(t("selectServer.direct"), width / 2, 20, 0xFFFFFFFF);
            g.text(t("addServer.enterIp"), width / 2 - 100 + 1, 100, 0xFFA0A0A0, true);
        }
    }

    /** What the player asked for needs the loaded game: its name, the still-loading line and bar, Cancel. */
    static final class Wait extends Screen {
        final String what;

        Wait(Nav nav, String what) {
            super(nav, "wait");
            this.what = what;
        }

        @Override
        void init() {
            widgets.add(button("gui.cancel", 200, this::close).bounds(width / 2 - 100, Math.max(height / 4 + 120 + 12, height / 2 + 24), 200, 20)); // below the name, line and bar at every size
        }

        @Override
        void render(NavGui g, int mx, int my) {
            super.render(g, mx, my);
            g.centered(what, width / 2, height / 2 - 30, 0xFFFFFFFF);
            float v = Math.max(0f, Math.min(1f, Instant.bar()));
            int y = height / 2 - 4;
            g.centered("Loading...", width / 2, y, 0xFFA0A0A0);
            float hb = halfBand(g.scale);
            int cx = width / 2, half = 50;
            float top = y + 12 + (1 - hb) / 2;
            g.blit("antimatter:white", cx - half, top, cx + half, top + hb, 0, 0, 1, 1, Tint.light(0x40FFFFFF));
            int w = Math.round(2 * half * v);
            if (w > 0) {
                g.blit("antimatter:white", cx - half, top, cx - half + w, top + hb, 0, 0, 1, 1, Tint.light(0xFFFFFFFF));
            }
        }

        @Override
        void close() {
            nav.unqueue();
            Instant.log("early menu: queued action cancelled");
            nav.back();
        }
    }

    /** For a test or a log line: the open screen's widgets as text. */
    synchronized String describe() {
        Screen s = stack.peek();
        if (s == null) {
            return "title";
        }
        StringBuilder b = new StringBuilder(path());
        for (W w : s.widgets) {
            b.append(" | ").append(w.getClass().getSimpleName()).append('@').append(w.x).append(',').append(w.y);
        }
        return b.toString();
    }

    static Supplier<String> fixed(String s) {
        return () -> s;
    }
}
