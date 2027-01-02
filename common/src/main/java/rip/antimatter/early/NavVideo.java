package rip.antimatter.early;

import rip.antimatter.core.Config;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.function.Supplier;

import static rip.antimatter.early.NavUi.*;

/** The video screen before the client exists. Only the game writes Antimatter preferences. */
final class NavVideo extends Nav.Screen {
    static final class Setting {
        private final String key;
        private final String label;
        private final String initial;

        public Setting(String key, String label, String initial) {
            this.key = key;
            this.label = label;
            this.initial = initial;
        }

        public String key() { return key; }
        public String label() { return label; }
        public String initial() { return initial; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Setting)) return false;
            Setting that = (Setting) value;
            return java.util.Objects.equals(this.key, that.key)
                    && java.util.Objects.equals(this.label, that.label)
                    && java.util.Objects.equals(this.initial, that.initial);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.key, this.label, this.initial);
        }

        boolean tuning() { return initial.equals("-"); }
        int group() { return tuning() ? 7 : VideoTabs.group(key); }
    }
    static final List<Setting> CATALOG = catalog();
    private final NavScreens recording;
    private final HardwareDefaults recommended = HardwareDefaults.preview();
    /** Distant Terrain's Auto on this adapter: simplified on integrated graphics. */
    private final int shadowPercent = HardwareDefaults.autoShadow(HardwareDefaults.previewClass())[0];
    private final boolean farAuto = HardwareDefaults.farSimplified("auto", HardwareDefaults.previewClass());
    private boolean fastFits;
    private final Properties saved = new Properties();
    private final Map<String, NavOptions.Opt> nativeOptions = new HashMap<>();
    private final List<Button> tabs = new ArrayList<>();
    private final double[] scroll = new double[VideoTabs.NAMES.size()];
    private int tab, expanded;
    private EditBox search;
    private Button clear;
    private boolean filtering;
    private boolean packOptions, low;
    private W left;
    ListW<OptionRow> list;

    NavVideo(Nav nav, NavScreens recording) {
        super(nav, "video");
        this.recording = recording;
        java.nio.file.Path cfg = nav.gameDir.resolve("config/antimatter.properties");
        if (Files.isRegularFile(cfg)) {
            try (BufferedReader reader = Files.newBufferedReader(cfg)) {
                saved.load(reader);
            } catch (IOException | IllegalArgumentException ignored) {
                saved.clear();
            }
        }
    }

    private static List<Setting> catalog() {
        List<Setting> entries = new ArrayList<>();
        for (rip.antimatter.core.Feature feature : rip.antimatter.core.Feature.values()) {
            if (!feature.available() || VideoPages.has(feature.id)) continue;
            String label = VanillaTitle.setting(feature.id);
            entries.add(new Setting(feature.id, label, String.valueOf(feature.normally)));
        }
        for (Config.Limit limit : Config.limits())
            entries.add(new Setting(limit.key, VanillaTitle.setting(limit.key), "-"));
        return Old.copyList(entries);
    }

    VideoTabs.View view() {
        return new VideoTabs.View(tab, search == null ? "" : search.text.toString(), expanded,
                list == null ? 0 : list.scroll, search != null && search.focused);
    }

    boolean packs() { return packs(nav, recording); }

    List<Button> tabs() { return tabs; }

    static boolean packs(Nav nav, NavScreens recording) {
        return rip.antimatter.shading.ShaderFile.present(nav.gameDir.resolve("mods"), Instant.VERSION, Instant.forge());
    }

    @Override
    void init() {
        VideoTabs.View previous = view();
        int l = width / 2 - 155;
        String title = t("options.videoTitle");
        Label heading = new Label(font(), () -> title, WHITE) {
            @Override
            void render(NavGui g, int mx, int my) {
                boolean waits = Config.pending();
                String name = waits ? "* Restart to apply" : title;
                if (g.glowing()) Glow.title(g.light, name, x, y, w, h, waits);
                else g.centered(name, x + w / 2, y + 5, -1);
            }
        };
        heading.x = l;
        heading.y = 4;
        heading.w = 108;
        heading.h = 18;
        widgets.add(heading);
        search = new EditBox(font(), l + 113, 4, 174, 18, "Search all settings...");
        search.text.append(previous.query());
        search.focused = previous.focus();
        search.changed = () -> {
            if (!filtering) scroll[tab] = list.scroll;
            fill(search.text.toString().trim().isEmpty() ? scroll[tab] : 0);
        };
        widgets.add(search);
        clear = new Button(() -> "x", 18, b -> show(tab)).bounds(l + 292, 4, 18, 18);
        widgets.add(clear);
        tabs.clear();
        for (int i = 0; i < VideoTabs.NAMES.size(); i++) {
            int page = i;
            if (i == VideoPages.ADVANCED) l += VideoTabs.GAP;
            Button tabButton = new Button(() -> VideoTabs.NAMES.get(page), VideoTabs.WIDTHS.get(page), b -> show(page)) {
                @Override void render(NavGui g, int mx, int my) {
                    if (!g.glowing()) { super.render(g, mx, my); return; }
                    if (page == VideoPages.ADVANCED) Glow.sign(g.light, light, x, y, w, h, GlowSigns.of("page.advanced"), !active, over(mx, my));
                    else Glow.tab(g.light, light, x, y, w, label.get(), !active, over(mx, my));
                }
            };
            widgets.add(tabButton.bounds(l, 27, tabButton.w, 20));
            l += tabButton.w;
            tabs.add(tabButton);
        }
        packOptions = packs();
        fastFits = packOptions;
        widgets.add(button("gui.done", 150, this::close).bounds(width / 2 - 75, height - 26, 150, 20));
        low = VideoTabs.low(height - 84);
        list = new ListW<OptionRow>(0, 51, width, height - 84, VideoTabs.row(height - 84), 310);
        list.selectable = false;
        widgets.add(0, list);
        collectOptions();
        fill(previous.scroll());
    }

    void collectOptions() {
        for (NavOptions.Opt o : NavOptions.video(nav.maxScale())) nativeOptions.put(o.key, o);
        nativeOptions.put("biomeBlendRadius", NavOptions.biomeBlend());
    }

    private W hot;
    private long since;

    @Override void render(NavGui g, int mx, int my) {
        super.render(g, mx, my);
        VersionLine.draw(g, width, height, false);
        W hovered = null;
        if (list.over(mx, my)) {
            for (int i = 0; i < list.entries.size(); i++) {
                int y = list.rowTop(i);
                if (my < y || my >= y + list.itemHeight) continue;
                for (W w : list.entries.get(i).children) {
                    if (w.over(mx, my)) hovered = w;
                }
            }
        }
        long now = System.nanoTime();
        if (hot != hovered) {
            hot = hovered;
            since = now;
        }
        if (hot != null && hot.help != null && now - since > 450_000_000L) {
            List<String> lines = g.font.split(Say.t(hot.help), Math.max(96, Math.min(245, width - 24)));
            int w = 0;
            for (String line : lines) w = Math.max(w, g.width(line));
            int x = Math.max(6, Math.min(width - w - 6, mx + 12));
            int y = Math.min(height - 10 * lines.size() - 6, my + 12);
            if (y < my + 6) y = Math.max(6, my - 10 * lines.size() - 8);
            g.fill(x - 4, y - 4, x + w + 4, y + 10 * lines.size() + 2, 0xf0100010);
            for (String line : lines) {
                g.text(line, x, y, -1, true);
                y += 10;
            }
        }
    }

    @Override void click(double mx, double my, int button) {
        search.focused = false;
        colorClicked = false;
        super.click(mx, my, button);
        if (!colorClicked) color.leave();
    }

    @Override void key(int key, int mods) {
        if (color.typing() && key != 256) {   // escape closes the page
            boolean control = (mods & 10) != 0;   // or command
            if (control && key == 86) color.paste(org.lwjgl.Sys.getClipboard());
            else color.key(key);
            return;
        }
        super.key(key, mods);
    }

    @Override void chr(int cp) {
        if (color.typing()) color.type(cp);
        else super.chr(cp);
    }

    // ---- the color of the menus, as in the game (client/ColorWidget)

    private boolean colorClicked;
    private final ColorRow color = new ColorRow(rgb -> {
        Tint.set(rgb);
        nav.videoEdits.put(Tint.KEY, Tint.name(rgb));
    });

    private final class Colors extends W {
        Colors() {
            w = ColorRow.WIDTH;
            h = 20;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            color.draw(g.light, x, y, w, h, mx - x, my - y, false);
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (button != 0 || !over(mx, my) || !color.click((float) mx - x, w)) return false;
            Instant.click();
            return colorClicked = true;
        }
    }

    private void show(int page) {
        if (!filtering) scroll[tab] = list.scroll;
        tab = page;
        search.text.setLength(0);
        fill(scroll[tab]);
    }

    private void fill(double offset) {
        list.entries.clear();
        String query = search.text.toString().trim().toLowerCase(Locale.ROOT);
        filtering = !query.isEmpty();
        clear.active = search.text.length() > 0;
        for (int i = 0; i < tabs.size(); i++) tabs.get(i).active = filtering || i != tab;
        rows(tab, query);
        list.setScroll(offset);
    }

    void rows(int page, String query) {
        if (recording != null) {
            for (List<NavScreens.Item> row : recording.video) for (NavScreens.Item item : row) {
                if (item.key().equals("option:options.fullscreen.resolution")
                        || nativeOptions.values().stream().anyMatch(o -> item.key().equals("option:" + o.caption))) continue;
                if (query.isEmpty() || (item.key() + " " + item.text()).toLowerCase(Locale.ROOT).contains(query))
                    add(foreign(item));
            }
            finishRow();
        }
        if (query.isEmpty()) page(page, query);
        else {
            for (int i = 0; i < VideoTabs.NAMES.size(); i++) page(i, query);
            if (list.entries.isEmpty()) add(new Label(font(), () -> "No matching settings", WHITE));
        }
        finishRow();
    }

    /** One page, or with a search what is found on it, below the name of the page. The game builds its own the same way (client/VideoList). */
    private void page(int page, String query) {
        boolean all = query.isEmpty();
        String heading = all ? null : VideoTabs.NAMES.get(page);
        for (String key : VideoPages.page(page)) {
            if (key.equals("-")) {
                if (all) finishRow();
                continue;
            }
            if (key.startsWith("#")) {
                if (all) heading = key.substring(1);
                continue;
            }
            if (!there(key)) continue;
            W w = null;
            List<Setting> more = Old.list();
            if (key.equals(VideoPages.GROUPS)) {
                if (!all) more = CATALOG.stream().filter(this::there).filter(o -> (o.label + " " + o.key).toLowerCase(Locale.ROOT).contains(query)).collect(java.util.stream.Collectors.toList());
                if (!all && more.isEmpty()) continue;
            } else if (key.equals(VideoPages.GOAL)) {
                if (!all && !Goal.matches(query)) continue;
            } else {
                w = control(key, wide(key) ? 310 : 150);
                String shown = w instanceof Button ? ((Button) w).label.get() : w instanceof Slider ? ((Slider) w).label.get() : ColorRow.NAME, text = shown + " " + Say.t(shown) + " " + VideoPages.words(key)
                        + (nativeOptions.containsKey(key) ? " " + nativeOptions.get(key).caption : "");
                if (!all && !text.toLowerCase(Locale.ROOT).contains(query)) continue;
                if (w.w == 150 && Goal.lockable(key) && nav.goal().equals(Goal.GRAPHICS)) w = new Kept(w, key);
            }
            if (heading != null && (!all || VideoPages.heading(page, low))) add(new Heading(heading));
            else if (heading != null) finishRow();
            heading = null;
            if (w != null) add(w);
            else if (key.equals(VideoPages.GOAL)) {
                finishRow();
                goal();
            } else if (all) groups();
            else for (Setting o : more) add(setting(o));
        }
        finishRow();
    }

    private static boolean wide(String key) {
        return key.equals("resolution") || key.equals("graphicsPreset") || key.equals(VideoPages.BENCHMARK);
    }

    private boolean there(String key) {
        switch (key) {
            case "land.distance": case "land.detail": case "land.speed": case "land.fog": return land();
            case "ui.discord": return rip.antimatter.discord.Discord.there();
            case VideoPages.ZOOM_CINEMATIC: return !get(VideoPages.ZOOM, "off").equals("off");
            case HardwareDefaults.SHADOW_KEY: case HardwareDefaults.SHADOW_REUSE_KEY: case VideoPages.PACKS: return packOptions;
            case HardwareDefaults.FAST_KEY: return packOptions && fastFits;
            case "macFullscreenMenuVisibility": return false; // only the game has it;
            default: return true;
        }
    }

    private boolean there(Setting o) {
        return packOptions || !o.key.startsWith("shaders.");
    }

    private void groups() {
        for (int i = 0; i < VideoTabs.GROUPS.size(); i++) {
            int group = i;
            int bit = 1 << i;
            boolean open = (expanded & bit) != 0;
            add(new Button(() -> VideoTabs.GROUPS.get(group), 310, b -> {
                expanded ^= bit;
                fill(list.scroll);
            }) {
                @Override
                void glow(NavGui g, boolean hot) {
                    List<Setting> all = CATALOG.stream().filter(o -> o.group() == group).filter(NavVideo.this::there).collect(java.util.stream.Collectors.toList());
                    int on = (int) all.stream().filter(o -> o.tuning() || get(o.key, o.initial).equals("true")).count();
                    Glow.group(g.light, GROUPS[group], x, y, w, h, label.get(), GlowSigns.of("group." + group), on, all.size(), open, hot);
                }
            });
            if (open) for (Setting o : CATALOG) if (o.group() == group && there(o)) add(setting(o));
        }
    }

    // ---- the presets: three large buttons and a small one, over two rows, as in the game (client/GoalRow)

    private final Glow.State[] GOALS = {new Glow.State(), new Glow.State(), new Glow.State(), new Glow.State()};

    private void goal() {
        List<W> all = new ArrayList<>(), lower = new ArrayList<>();
        for (int i = 0; i < Goal.ALL.size(); i++) {
            W b = new Big(Goal.ALL.get(i), GOALS[i]);
            all.add(b);
            lower.add(new Lower(b));
        }
        list.entries.add(row(all));
        list.entries.add(row(lower));
        list.entries.add(new OptionRow(width, new Note(), null));
    }

    /** The line below the presets, as in the game: what the chosen one does, and under Best Graphics how many settings are locked. */
    private final class Note extends W {
        private static final int WORD = 60;

        Note() {
            w = 310;
            h = 20;
        }

        private int locks() {
            return nav.goal().equals(Goal.GRAPHICS) ? nav.locks().size() : -1;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            int locks = locks();
            String s = Goal.line(nav.goal(), Math.max(0, locks));
            if (g.glowing()) Glow.note(g.light, s, x, y, locks > 0 ? w - WORD - 4 : w, h, locks);
            else g.text(Say.t(s), x + 1, y + 6, 0xFFA0A0A0, true);
            if (locks <= 0) return;
            if (g.glowing()) Glow.word(g.light, UNLOCK, x + w - WORD, y, WORD, h, Goal.UNLOCK_ALL, word(mx, my));
            else g.text(Say.t(Goal.UNLOCK_ALL), x + w - font().width(Say.t(Goal.UNLOCK_ALL)), y + 6, word(mx, my) ? 0xFFFFFFFF : 0xFFC0C0C0, true);
        }

        private boolean word(double mx, double my) {
            return over(mx, my) && mx >= x + w - WORD;
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (button != 0 || locks() <= 0 || !word(mx, my)) return false;
            Instant.click();
            for (String k : Old.copyList(nav.locks())) nav.lock(k, false);
            return true;
        }
    }

    private static final Glow.State UNLOCK = new Glow.State();
    /** Outlive the rows. */
    private static final Map<String, Glow.State> LOCKS = new HashMap<>();

    /** A setting Best Graphics adjusts, and the lock behind it (client/LockButton). */
    final class Kept extends W {
        final W control;
        final String key;
        final Glow.State light;

        Kept(W control, String key) {
            this.control = control;
            this.key = key;
            light = LOCKS.computeIfAbsent(key, k -> new Glow.State());
            control.w = Goal.LOCKED;
            w = 150;
            h = control.h;
        }

        private boolean lock(double mx, double my) {
            return over(mx, my) && mx >= x + w - Goal.LOCK;
        }

        /** How far and how fine the land is as long as it finds it out by itself only the game knows. */
        private boolean known() {
            return !Goal.land(key) || !Goal.auto(get(key, "auto"));
        }

        @Override
        void render(NavGui g, int mx, int my) {
            control.x = x;
            control.y = y;
            control.render(g, mx, my);
            boolean shut = nav.locked(key), hot = known() && lock(mx, my);
            int at = x + w - Goal.LOCK;
            if (g.glowing()) {
                Glow.lock(g.light, light, at, y, Goal.LOCK, h, shut, hot);
                return;
            }
            g.sprite(hot ? "widget/button_highlighted" : "widget/button", at, y, Goal.LOCK, h);
            Glow.padlock(g.light, at + 3, y + 5, shut ? 1 : 0, shut ? 1 : .6f);
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (!lock(mx, my)) return control.click(mx, my, button);
            if (button != 0 || !known()) return false;
            Instant.click();
            nav.lock(key, !nav.locked(key));
            return true;
        }

        @Override
        boolean drag(double mx, double my, int button, double dx, double dy) {
            return control.drag(mx, my, button, dx, dy);
        }

        @Override
        boolean release(double mx, double my, int button) {
            return control.release(mx, my, button);
        }
    }

    private OptionRow row(List<W> four) {
        OptionRow row = new OptionRow(width, four.get(0), four.get(1));
        row.children.addAll(four.subList(2, four.size()));
        return row;
    }

    private final class Big extends W {
        final String goal;
        final Glow.State light;

        Big(String goal, Glow.State light) {
            this.goal = goal;
            this.help = Goal.help(goal);
            this.light = light;
            w = Goal.width(goal);
            h = Goal.height(list.itemHeight);
        }

        // The row can move for a click before its first render.
        @Override void inRow(int left, int top) {
            super.inRow(left + Goal.shift(goal), top);
        }

        @Override
        void render(NavGui g, int mx, int my) {
            draw(g, mx, my);
        }

        void draw(NavGui g, int mx, int my) {
            boolean chosen = goal.equals(nav.goal()), hot = over(mx, my);
            if (g.glowing()) {
                Goal.button(g.light, light, x, y, w, h, goal, chosen, hot);
                return;
            }
            g.sprite(hot ? "widget/button_highlighted" : "widget/button", x, y, w, h);
            if (chosen) frame(g, x, y, w, h);
            g.centered(Goal.name(goal), x + w / 2, y + (h - 8) / 2, WHITE);
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (button != 0 || !over(mx, my)) return false;
            nav.goal(goal);
            fill(list.scroll);   // the locks come and go with Best Graphics
            return true;
        }
    }

    /** The part of a large button in the row below it. */
    private final class Lower extends W {
        final Big button;

        Lower(W button) {
            this.button = (Big) button;
            w = button.w;
            h = this.button.h - list.itemHeight;
        }

        @Override void inRow(int left, int top) {
            button.inRow(left, top - list.itemHeight);
            super.inRow(button.x, top);
        }

        @Override
        void render(NavGui g, int mx, int my) {
            if (y >= list.y) return;   // the row above is still in view and has drawn all of it
            button.draw(g, mx, my);
        }

        @Override
        boolean click(double mx, double my, int b) {
            return button.click(mx, my, b);
        }
    }

    private static void frame(NavGui g, int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + 1, WHITE);
        g.fill(x, y + h - 1, x + w, y + h, WHITE);
        g.fill(x, y, x + 1, y + h, WHITE);
        g.fill(x + w - 1, y, x + w, y + h, WHITE);
    }

    /** A section title: the same text, colour and rule as the game's SectionHeading. */
    private final class Heading extends W {
        final String text;

        Heading(String text) {
            this.text = text;
            this.w = 310;
            this.h = 20;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            if (g.glowing()) Glow.heading(g.light, text, x, y, w);
            else g.text(text, x + 2, y + 6, -1, true);
        }
    }

    private void add(W w) {
        if (w.w != 150) {
            finishRow();
            list.entries.add(new OptionRow(width, w, null));
        } else if (left == null) left = w;
        else {
            list.entries.add(new OptionRow(width, left, w));
            left = null;
        }
    }

    private void finishRow() {
        if (left != null) list.entries.add(new OptionRow(width, left, null));
        left = null;
    }

    private String get(String key, String def) {
        if (HardwareDefaults.KEYS.contains(key)) {
            def = Boolean.toString(recommended.value(key));
            if (nav.videoEdits.containsKey(HardwareDefaults.RESET_KEY)) return nav.videoEdits.getOrDefault(key, def);
        }
        if (HardwareDefaults.SCALE_KEYS.contains(key) && nav.videoEdits.containsKey(HardwareDefaults.RESET_KEY)) {
            return nav.videoEdits.getOrDefault(key, def);
        }
        // Before the first start of all nothing is saved yet: what it is going to set.
        return nav.videoEdits.getOrDefault(key, nav.saved.getProperty(key, saved.isEmpty() && nav.goal().equals(Goal.DEFAULT) ? Goal.plain().getOrDefault(key, def) : def));
    }

    private W setting(Setting o) {
        if (!o.tuning()) return cycle(o.key, o.label, 310, o.initial, "true", "false");
        Button b = new Button(() -> (Config.changed(o.key) ? "* " : "") + o.label + ": " + Config.number(o.key) + "...",
                310, c -> nav.queue("tuning", null, null, "number:" + o.key, o.label));
        for (Config.Limit t : Config.limits()) if (o.key.equals(t.key))
            b.help = t.help + " Default " + t.initial + ". Restart to apply.";
        return b;
    }

    /** Outlives the rows, which are made again whenever a group opens. */
    private final Glow.State[] GROUPS = java.util.stream.Stream.generate(Glow.State::new).limit(VideoTabs.GROUPS.size()).toArray(Glow.State[]::new);

    private W control(String key, int w) {
        W control = make(key, w);
        if (control instanceof Slider) ((Slider) control).key = key;
        if (control instanceof Button) {
            Button b = (Button) control;
            b.key = key;
            switch (key) {
                case "frame.generation": choose(b, Old.list("Off", "2x", "4x"), this::mode); break;
                case "render.scale": choose(b, Old.list("off", "auto", "90", "75", "66", "50"), this::scaleMode); break;
                case HardwareDefaults.SHARPEN_KEY: choose(b, Old.list("auto", "off", "25", "50", "75", "100"), () -> get(key, "auto")); break;
                case HardwareDefaults.FAST_KEY: choose(b, HardwareDefaults.FAST_MODES, () -> get(key, "auto")); break;
                case HardwareDefaults.SHADOW_KEY: choose(b, Old.list("auto", "off", "75", "50"), () -> get(key, "auto")); break;
                case "terrain.farTerrain": choose(b, HardwareDefaults.FAR_TERRAIN_MODES, this::farMode); break;
                default: {
                    break;
                }
            }
        }
        String help = VideoPages.help(key);
        if (help == null && nativeOptions.containsKey(key)) help = VanillaTitle.help(nativeOptions.get(key).caption);
        if (help == null) help = VanillaTitle.help(key);
        if (help == null && key.equals("resolution")) help = VanillaTitle.help("options.fullscreen.resolution");
        if (help != null) control.help = help;
        return control;
    }

    private static void choose(Button b, List<String> values, Supplier<String> value) {
        b.count = values.size();
        b.index = () -> Math.max(0, values.indexOf(value.get()));
    }

    private W make(String key, int w) {
        if (nativeOptions.containsKey(key)) return nav.optionWidget(nativeOptions.get(key), w);
        switch (key) {
            case "resolution": {
                Slider monitor = new Slider(310, () -> Monitor.at(nav.opts), value -> Monitor.select(nav.opts, value),
                        () -> NavOptions.generic(nav.vt, t("options.fullscreen.resolution"), Monitor.label(nav.opts, nav.vt)));
                monitor.active = Monitor.size() > 0;
                return monitor;
            }
            case "frame.generation":
                return new Button(() -> "Frame Generation: " + mode(), w, b -> {
                String next;
                switch (mode()) {
                    case "Off": next = "2x"; break;
                    case "2x": next = "4x"; break;
                    default: next = "Off"; break;
                }
                nav.videoEdits.put(key, Boolean.toString(!next.equals("Off")));
                if (!next.equals("Off")) nav.videoEdits.put("framegen.mode", next);
            });
            case "render.scale":
                return new Button(() -> "Render Scale: " + scale(), w, b -> {
                // Off, Auto, 90, 75, 66, 50, then Off again
                List<String> order = Old.list("off", "auto", "90", "75", "66", "50");
                String next = order.get((order.indexOf(scaleMode()) + 1) % order.size());
                nav.videoEdits.put(key, Boolean.toString(!next.equals("off")));
                if (!next.equals("off")) nav.videoEdits.put(HardwareDefaults.SCALE_MODE_KEY, next);
            });
            case HardwareDefaults.SHARPEN_KEY:
                return new Button(() -> "Sharpening: " + (java.util.Objects.equals(get(key, "auto"), "auto") ? ("Auto (50%)") : (java.util.Objects.equals(get(key, "auto"), "off") ? ("Off") : (get(key, "auto") + "%"))), w, b -> {
                List<String> order = Old.list("auto", "off", "25", "50", "75", "100");
                nav.videoEdits.put(key, order.get((order.indexOf(get(key, "auto")) + 1) % order.size()));
            });
            case HardwareDefaults.SHADOW_KEY:
                return new Button(() -> "Shadow Quality: " + (java.util.Objects.equals(get(key, "auto"), "auto") ? ("Auto (" + (shadowPercent == 100 ? "Full" : shadowPercent + "%") + ")") : (java.util.Objects.equals(get(key, "auto"), "off") ? ("Full") : (get(key, "auto") + "%"))), w, b -> {
                List<String> order = Old.list("auto", "off", "75", "50");
                nav.videoEdits.put(key, order.get((order.indexOf(get(key, "auto")) + 1) % order.size()));
            });
            case HardwareDefaults.FAST_KEY:
                return new Button(() -> "Shader Upscaling: " + (java.util.Objects.equals(get(key, "auto"), "auto") ? ("Auto") : (java.util.Objects.equals(get(key, "auto"), "off") ? ("Off") : (get(key, "auto") + "%"))), w, b -> nav.videoEdits.put(key, HardwareDefaults.FAST_MODES.get((HardwareDefaults.FAST_MODES.indexOf(get(key, "auto")) + 1) % HardwareDefaults.FAST_MODES.size())));
            case VideoPages.SHOW_FPS: return cycle(key, "Show FPS", w, "off", "off", "fps", "performance");
            case Tint.KEY: return new Colors();
            case VideoPages.PACKS: return later("Shader Packs...", w);
            case VideoPages.BENCHMARK: return later(VideoTabs.BENCHMARK, w);
            case HardwareDefaults.SHADOW_REUSE_KEY: return cycle(key, "Shadow Reuse", w, "true", "true", "false");
            case "terrain.fogCull": return cycle(key, "Fog Culling", w, "true", "true", "false");
            case "ui.loadingFade": return cycle(key, "Loading Screen Fade", w, "false", "true", "false");
            case "ui.discord": return cycle(key, "Discord Status", w, "false", "true", "false");
            case "cosmetics.tabStar": return cycle(key, "Player List Star", w, "false", "true", "false");
            case "terrain.leafCull": return cycle(key, "Leaf Culling", w, "true", "true", "false");
            case "terrain.distantLand": {
                Button b = cycle(key, "Distant Land", w, landStart(), "true", "false");
                java.util.function.Consumer<Button> press = b.press;
                b.press = x -> {
                    press.accept(x);
                    fill(list.scroll); // its sliders come and go with it
                };
                return b;
            }
            case "land.distance":
                return new Slider(w, () -> at(get(key, "0")) / (double) (LAND.size() - 1), v -> nav.videoEdits.put(key, Integer.toString(LAND.get((int) Math.round(v * (LAND.size() - 1))))),
                    () -> "Land Distance: " + (at(get(key, "0")) == 0 ? "Auto" : LAND.get(at(get(key, "0"))) + " Chunks"));
            case "land.detail": return cycle(key, "Land Detail", w, "auto", "auto", "low", "medium", "high", "ultra");
            case "land.speed": return cycle(key, "Land Building", w, "auto", "auto", "gentle", "fast");
            case "land.fog":
                return new Slider(w, () -> fog() / 200.0, v -> nav.videoEdits.put(key, Integer.toString((int) Math.round(v * 8) * 25)),
                    () -> "Land Fog: " + (fog() == 0 ? "OFF" : fog() + "%"));
            case VideoPages.ZOOM: {
                Button b = cycle(key, "Zoom", w, "off", "off", "normal", "scroll");
                java.util.function.Consumer<Button> press = b.press;
                b.press = x -> {
                    press.accept(x);
                    fill(list.scroll); // the camera's setting comes and goes with it
                };
                return b;
            }
            case VideoPages.ZOOM_CINEMATIC: return cycle(key, "Cinematic Zoom", w, "true", "true", "false");
            case "theme.settings": return cycle(key, "Theme in Settings", w, "true", "true", "false");
            case "theme.game": return cycle(key, "Theme in All Menus", w, "false", "true", "false");
            case VideoPages.LOADING: return cycle(key, "Loading Screen", w, "antimatter", "antimatter", "minecraft");
            case "terrain.farTerrain":
                return new Button(() -> "Distant Terrain: " + (java.util.Objects.equals(farMode(), "full") ? ("Full") : (java.util.Objects.equals(farMode(), "simplified") ? ("Simplified") : ("Auto (" + (farAuto ? "Simplified" : "Full") + ")"))), w, b -> {
                // Auto, Full, Simplified, then Auto again
                List<String> order = HardwareDefaults.FAR_TERRAIN_MODES;
                String next = order.get((order.indexOf(farMode()) + 1) % order.size());
                nav.videoEdits.put(HardwareDefaults.FAR_TERRAIN_MODE_KEY, next);
                if (!next.equals("full")) nav.videoEdits.put(key, "true");
            });
            case "terrain.occlusion": return cycle(key, "Terrain Culling", w, "true", "true", "false");
            case "render.entityCull": return cycle(key, "Entity Culling", w, "true", "true", "false");
            case "inventory.dimming":
                return new Slider(w, () -> dimming() / 100.0,
                    v -> nav.videoEdits.put(key, Long.toString(Math.round(v * 100))),
                    () -> "Inventory Dimming: " + (java.util.Objects.equals(dimming(), 0) ? ("Off") : (java.util.Objects.equals(dimming(), 50) ? ("Default") : (dimming() + "%"))));
            case "inventory.blur":
                return new Slider(w, () -> blur() / 10.0, v -> nav.videoEdits.put(key, Long.toString(Math.round(v * 10))),
                    () -> "Inventory Blur: " + (blur() == 0 ? "OFF" : blur()));
            case "hud.corner": return cycle(key, "Overlay Position", w, "left", "left", "right", "bottomLeft", "bottomRight");
            case "hud.size": return cycle(key, "Overlay Size", w, "normal", "small", "normal", "large");
            default: throw new IllegalArgumentException(key);
        }
    }

    /** As land/LandWish.DISTANCES. */
    private static final List<Integer> LAND = Old.list(0, 32, 48, 64, 96, 128, 192, 256, 384, 512, 768, 1024);

    /** Never enable Distant Land implicitly. */
    private String landStart() {
        return "false";
    }

    private boolean land() {
        return get("terrain.distantLand", landStart()).equals("true");
    }

    private static int at(String chunks) {
        try {
            return Math.max(0, LAND.indexOf(Integer.parseInt(chunks.trim())));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String mode() {
        return Boolean.parseBoolean(get("frame.generation", "false")) ? get("framegen.mode", "2x") : "Off";
    }

    /** auto, full or simplified, as the game will apply it (full while terrain.farTerrain is off). */
    private String farMode() {
        if (!Boolean.parseBoolean(get("terrain.farTerrain", "true"))) return "full";
        String mode = get(HardwareDefaults.FAR_TERRAIN_MODE_KEY, "auto");
        return HardwareDefaults.FAR_TERRAIN_MODES.contains(mode) ? mode : "auto";
    }

    /** off, auto, 90, 75, 66 or 50, as the game will apply it. */
    private String scaleMode() {
        if (!Boolean.parseBoolean(get(HardwareDefaults.SCALE_KEY, "true"))) return "off";
        String mode = get(HardwareDefaults.SCALE_MODE_KEY, "auto");
        return Old.list("auto", "90", "75", "66", "50").contains(mode) ? mode : "auto";
    }

    private String scale() {
        String mode = scaleMode();
        switch (mode) {
            case "off": return "Off";
            case "auto": return "Auto (" + (recommended.worldScale() >= 100 ? "Off" : recommended.worldScale() + "%") + ")";
            default: return mode + "%";
        }
    }

    private int fog() {
        try { return Old.clamp(Integer.parseInt(get("land.fog", "100")), 0, 200); }
        catch (NumberFormatException ignore) { return 100; }
    }

    private int dimming() {
        try { return Old.clamp(Integer.parseInt(get("inventory.dimming", "50")), 0, 100); }
        catch (NumberFormatException ignore) { return 50; }
    }

    private int blur() {
        try { return Old.clamp(Integer.parseInt(get("inventory.blur", "0")), 0, 10); }
        catch (NumberFormatException ignore) { return 0; }
    }

    private Button cycle(String key, String label, int width, String def, String... values) {
        Supplier<String> value = () -> get(key, def);
        // Paired switches (Graphics and Overlay pages) read as the game's own buttons do: ON and OFF. Full width rows
        // (search results, Advanced) keep On and Off, as the game's Antimatter rows show them.
        boolean onOff = width == 150 && values.length == 2 && values[0].equals("true") && values[1].equals("false");
        Button button = new Button(() -> (Config.changed(key) ? "* " : "") + label + ": " + (onOff ? (value.get().equals("true") ? "ON" : "OFF") : display(value.get())), width, b -> {
            int index = Old.list(values).indexOf(value.get());
            nav.videoEdits.put(key, values[(index + 1) % values.length]);
        });
        button.key = key;
        button.help = VanillaTitle.help(key);
        if (button.help == null && rip.antimatter.core.Feature.byId(key) != null)
            button.help = rip.antimatter.core.Feature.byId(key).text;
        button.count = values.length;
        button.index = () -> Math.max(0, Old.list(values).indexOf(value.get()));
        return button;
    }

    private static String display(String v) {
        switch (v) {
            case "true": return "On";
            case "false": return "Off";
            case "left": return "Top left";
            case "right": return "Top right";
            case "bottomLeft": return "Bottom left";
            case "bottomRight": return "Bottom right";
            case "fps": return "FPS";
            case "performance": return "Stats";
            case "": return "?";
            default: return Character.toUpperCase(v.charAt(0)) + v.substring(1);
        }
    }
}
