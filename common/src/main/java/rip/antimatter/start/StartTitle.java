package rip.antimatter.start;

import rip.antimatter.early.Glow;
import rip.antimatter.early.GlowLoading;
import rip.antimatter.early.Tint;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** The title screen as the game lays it out: where every button and text goes for a window of any size, and what lies under the mouse. */
final class StartTitle {
    /** What the picture shows: everything, or, next to other mods, the title as it was at the last start, or, when another screen follows, Antimatter's loading screen or only Minecraft's logo. */
    enum Kind { TITLE, SHOT, LOGO, LOADING }

    /** A place to press. id is what the game's own button does. */
    record Spot(String id, int x, int y, int w, int h, String text, String icon, int iconSize, boolean active) {
        boolean holds(double mx, double my) {
            return mx >= x && my >= y && mx < x + w && my < y + h;
        }
    }

    /** A picture that keeps its edges when it is made larger. */
    private record Frame(StartAtlas.Image i, int width, int height, int left, int top, int right, int bottom, boolean slices, boolean stretch) {
    }

    private static final int WHITE = -1, BLACK = 0xFF000000, GRAY = 0xFFA0A0A0, YELLOW = 0xFFFFFF00;
    final StartAtlas atlas = new StartAtlas();
    final Kind kind;
    /** The title of the last start, and its pieces on the sheet. Null: there is none. */
    final StartShot shot;
    private final List<StartAtlas.Image> pieces = new ArrayList<>(), lit = new ArrayList<>();
    private final StartText font;
    private final Function<String, String> words;
    private final StartAtlas.Image logo, edition, overlay;
    private final Map<String, StartAtlas.Image> icons = new java.util.HashMap<>();
    private Frame button, hovered, off, hint, hintEdge;
    /** What the small buttons say when the mouse is on them, in lines of at most 170. */
    private final Map<String, List<String>> hints = new java.util.HashMap<>();
    /** The yellow line beside the logo. Null: none. */
    final String splash;
    private int splashWidth, creditsWidth;
    private final List<String> left, right;
    private final boolean online;
    private final String mods, note;
    /** Lines in the middle of the upper edge: colour, text. */
    private final List<String[]> top = new ArrayList<>();
    private final List<Spot> spots = new ArrayList<>();
    private int width, height;
    /** The button whose work waits for the game: it stays lit. */
    String pressed;

    /** What an edition adds to Minecraft's title. left, right: lines above the lower edge, from the bottom up. top: "colour text". mods: the picture on the loader's button for the list of mods, or null. note: a small line under the logo alone. */
    record Extra(List<String> left, List<String> right, List<String> top, String mods, String modsHint, String note) {
    }

    /** splash: the line beside the logo, null: one by chance. */
    StartTitle(StartFiles files, Kind kind, Extra extra, boolean online, String splashLine) throws IOException {
        this(files, kind, extra, online, splashLine, null);
    }

    StartTitle(StartFiles files, Kind kind, Extra extra, boolean online, String splashLine, StartShot shot) throws IOException {
        this.kind = kind;
        this.shot = shot;
        if (kind == Kind.LOADING) {   // made of rectangles alone
            this.online = false;
            mods = note = splash = null;
            left = right = List.of();
            words = null;
            font = null;
            logo = edition = overlay = null;
            return;
        }
        this.online = online;
        this.mods = extra.mods;
        List<String> left = kind != Kind.TITLE ? List.of() : extra.left, right = kind != Kind.TITLE ? List.of() : extra.right;   // who knows how many mods there are
        String lang = files.option("lang", "en_us"), text = lang.equals("en_us") ? null : files.text("minecraft/lang/" + lang + ".json"), english = files.text("minecraft/lang/en_us.json");
        words = key -> {
            String s = text == null ? null : word(text, key);
            if (s == null && english != null) s = word(english, key);
            return s == null ? key : s;
        };
        this.left = left.stream().map(l -> l.replace("{modded}", words.apply("menu.modded"))).toList();
        this.right = right;
        logo = picture(files, "minecraft/textures/gui/title/minecraft.png");
        edition = picture(files, "minecraft/textures/gui/title/edition.png");
        overlay = picture(files, "minecraft/textures/gui/title/background/panorama_overlay.png");
        note = kind == Kind.LOGO ? extra.note : null;
        if (kind == Kind.LOGO && note == null) {
            font = null;
            splash = null;
            return;
        }
        boolean toLeft = lang.startsWith("ar_") || lang.startsWith("he_") || lang.startsWith("fa_") || lang.startsWith("yi_") || lang.startsWith("ur_") || lang.startsWith("azb_") || lang.startsWith("ckb_");
        font = new StartText(files, atlas, files.on("forceUnicodeFont", false), files.on("japaneseGlyphVariants", java.util.Locale.getDefault().getLanguage().equalsIgnoreCase("ja")), toLeft);
        if (kind == Kind.LOGO) {
            font.need(note);
            splash = null;
            return;
        }
        String[][] said2 = {{"friends/friends", "gui.friends.open.tooltip"}, {"icon/language", "options.language.tooltip"}, {"icon/accessibility", "options.accessibility.tooltip"}};
        if (kind == Kind.SHOT) {
            for (StartShot.Piece p : shot.pieces) pieces.add(atlas.picture(p.w(), p.h(), p.rgba()));
            for (StartShot.Piece p : shot.lit) lit.add(p == null ? null : atlas.picture(p.w(), p.h(), p.rgba()));
            for (StartShot.Spot s : shot.spots) spots.add(new Spot(s.id(), s.x(), s.y(), s.w(), s.h(), null, null, 0, true));
            splash = !shot.splash || files.on("hideSplashTexts", false) ? null : splashLine != null ? splashLine : splash(files);
            font.need(splash);
            if (splash != null) splashWidth = font.width(splash);
            for (String[] h : said2) {
                if (spot(h[0]) == null) continue;
                font.need(words.apply(h[1]));
                hints.put(h[0], lines(words.apply(h[1])));
            }
            hint = frame(files, "tooltip/background");
            hintEdge = frame(files, "tooltip/frame");
            return;
        }
        for (String t : extra.top) top.add(t.split(" ", 2));
        button = frame(files, "widget/button");
        hovered = frame(files, "widget/button_highlighted");
        off = online ? null : frame(files, "widget/button_disabled");
        for (String i : new String[]{"friends/friends", "icon/language", "icon/accessibility"}) icons.put(i, picture(files, "minecraft/textures/gui/sprites/" + i + ".png"));
        if (mods != null) icons.put("mods", picture(files, mods));
        String said = files.on("hideSplashTexts", false) ? null : splashLine != null ? splashLine : splash(files);
        String[] all = {"menu.singleplayer", "menu.multiplayer", "menu.online", "menu.options", "menu.quit", "title.credits"};
        for (String k : all) font.need(words.apply(k));
        for (String l : this.left) font.need(l);
        for (String l : right) font.need(l);
        for (String[] l : top) font.need(l[1]);
        font.need(said);
        for (String[] h : said2) font.need(words.apply(h[1]));
        if (mods != null) font.need(extra.modsHint);
        hint = frame(files, "tooltip/background");
        hintEdge = frame(files, "tooltip/frame");
        for (String[] h : said2) hints.put(h[0], lines(words.apply(h[1])));
        if (mods != null) hints.put("mods", lines(extra.modsHint));
        splash = said;
        creditsWidth = font.width(words.apply("title.credits"));
        if (splash != null) splashWidth = font.width(splash);
    }

    private List<String> lines(String t) throws IOException {
        List<String> out = new ArrayList<>();
        StringBuilder l = new StringBuilder();
        for (String w : t.split(" ")) {
            if (!l.isEmpty() && font.width(l + " " + w) > 170) {
                out.add(l.toString());
                l.setLength(0);
            }
            l.append(l.isEmpty() ? "" : " ").append(w);
        }
        out.add(l.toString());
        return out;
    }

    /** One text of a language file, found without reading the whole file as JSON. */
    private static String word(String file, String key) {
        for (int i = file.indexOf('"' + key + '"'); i >= 0; i = file.indexOf('"' + key + '"', i + 1)) {
            int a = i + key.length() + 2;
            while (file.charAt(a) <= ' ') a++;
            if (file.charAt(a) != ':') continue;
            a = file.indexOf('"', a) + 1;
            int e = a;
            while (file.charAt(e) != '"') e += file.charAt(e) == '\\' ? 2 : 1;
            return StartJson.plain(file.substring(a, e));
        }
        return null;
    }

    /** The game shows the same line afterwards. */
    private static String splash(StartFiles files) {
        java.time.MonthDay day = java.time.MonthDay.now();
        if (day.equals(java.time.MonthDay.of(12, 24))) return "Merry X-mas!";
        if (day.equals(java.time.MonthDay.of(1, 1))) return "Happy new year!";
        if (day.equals(java.time.MonthDay.of(10, 31))) return "OOoooOOOoooo! Spooky!";
        String t = files.text("minecraft/texts/splashes.txt");
        if (t == null) return null;
        List<String> l = t.lines().map(String::trim).filter(s -> s.hashCode() != 125780783).toList();
        return l.isEmpty() ? null : l.get(new java.util.Random().nextInt(l.size()));
    }

    private StartAtlas.Image picture(StartFiles files, String path) throws IOException {
        byte[] b = files.asset(path);
        if (b == null) throw new IOException(path + " is missing");
        return atlas.decode(b);
    }

    private Frame frame(StartFiles files, String name) throws IOException {
        String path = "minecraft/textures/gui/sprites/" + name + ".png", meta = files.text(path + ".mcmeta");
        StartAtlas.Image i = picture(files, path);
        Object s = meta == null ? null : StartJson.at(StartJson.parse(meta), "gui", "scaling");
        if (!"nine_slice".equals(StartJson.at(s, "type"))) return new Frame(i, i.width(), i.height(), 0, 0, 0, 0, false, true);
        Object b = StartJson.at(s, "border");
        int all = StartJson.number(b, 0);
        return new Frame(i, StartJson.number(StartJson.at(s, "width"), 200), StartJson.number(StartJson.at(s, "height"), 20), StartJson.number(StartJson.at(b, "left"), all), StartJson.number(StartJson.at(b, "top"), all),
                StartJson.number(StartJson.at(b, "right"), all), StartJson.number(StartJson.at(b, "bottom"), all), true, Boolean.TRUE.equals(StartJson.at(s, "stretch_inner")));
    }

    /** Places everything for an interface of this size. */
    void lay(int w, int h) {
        if (w == width && h == height) return;
        width = w;
        height = h;
        if (kind == Kind.SHOT) return;   // its places are as they were
        spots.clear();
        if (kind != Kind.TITLE) return;
        int y = h / 4 + 48, x = w / 2 - 100;
        add("menu.singleplayer", x, y, 200, true);
        add("menu.multiplayer", x, y += 24, 200, online);
        add("menu.online", x, y += 24, 200, online);
        y += 24;
        String[] small = mods != null ? new String[]{"mods", "friends/friends", "icon/language", "icon/accessibility"} : new String[]{"friends/friends", "icon/language", "icon/accessibility"};
        for (int i = 0; i < small.length; i++) {
            int total = small.length * 20 + (small.length - 1) * 4;
            spots.add(new Spot(small[i], w / 2 - total / 2 + i * 24, y, 20, 20, null, small[i], small[i].startsWith("friends") ? 16 : 15, true));
        }
        add("menu.options", x, y += 24, 98, true);
        add("menu.quit", w / 2 + 2, y, 98, true);
        spots.add(new Spot("title.credits", w - creditsWidth - 2, h - 10, creditsWidth, 10, null, null, 0, true));
    }

    private void add(String key, int x, int y, int w, boolean active) {
        spots.add(new Spot(key, x, y, w, 20, words.apply(key), null, 0, active));
    }

    Spot at(double mx, double my) {
        for (Spot s : spots) if (s.active && s.holds(mx, my)) return s;
        return null;
    }

    /** The same for a click: next to other mods something may lie there that is no button to the game. The click is kept, the game knows what it means. */
    Spot pressed(double mx, double my) {
        Spot s = at(mx, my);
        if (s != null || shot == null || mx < 0 || my < 0 || !shot.solid((int) (mx * shot.scale), (int) (my * shot.scale))) return s;
        return spot(FREE + (int) mx + "," + (int) my);
    }

    /** The name of a click on no button. */
    static final String FREE = "@at ";

    Spot spot(String id) {
        for (Spot s : spots) if (s.id.equals(id)) return s;
        if (!id.startsWith(FREE)) return null;
        String[] at = id.substring(FREE.length()).split(",");
        return new Spot(id, Integer.parseInt(at[0]), Integer.parseInt(at[1]), 0, 0, null, null, 0, true);
    }

    /** Marks everything any later picture can need, so it gets a place on the sheet. */
    void touch(StartQuads q) throws IOException {
        if (kind == Kind.LOADING) return;
        for (Spot s : spots) draw(q, s.x + s.w / 2, s.y + s.h / 2, 0);
        draw(q, -1, -1, 0);
        q.clear();
    }

    private final GlowLoading loading = new GlowLoading();

    /** The loading screen, for a window of w by h pixels and an interface unit of {@code unit} of them. */
    void loading(StartQuads q, int w, int h, int unit, float progress, boolean calm) {
        q.clear();
        q.light(atlas.white, 0, 0, (float) w / unit, (float) h / unit, BLACK, BLACK, BLACK, BLACK);
        loading.draw(new Glow.Canvas() {
            @Override
            public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
                q.light(atlas.white, x0, y0, x1, y1, Tint.light(tl), Tint.light(tr), Tint.light(bl), Tint.light(br));
            }

            @Override
            public void text(String s, float x, float y, float scale, int argb) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int width(String s) {
                return 0;
            }

            @Override
            public float pixel() {
                return 1f / unit;
            }
        }, (float) w / unit, (float) h / unit, progress, 1, calm);
    }

    /** All rectangles of the picture with the mouse at mx, my. ms: the game's clock. */
    void draw(StartQuads q, double mx, double my, long ms) throws IOException {
        q.clear();
        if (shot != null) {
            shot(q, mx, my, ms);
            return;
        }
        q.quad(overlay, 0, 0, width, height, 0, 0, overlay.width(), overlay.height(), WHITE, null);
        for (Spot s : spots) {
            boolean over = s.active && (s.holds((int) mx, (int) my) || s.id.equals(pressed));
            if (s.id.equals("title.credits")) {
                String t = words.apply(s.id);
                font.write(q, t, s.x, s.y, WHITE, null);
                if (over) font.line(q, atlas.white, s.x, s.x + creditsWidth, s.y, WHITE);
                continue;
            }
            stretch(q, !s.active ? off : over ? hovered : button, s.x, s.y, s.w, s.h);
            if (s.icon != null) {
                StartAtlas.Image i = icons.get(s.icon);
                int x = s.x + s.w / 2 - s.iconSize / 2, y = s.y + s.h / 2 - s.iconSize / 2 - (s.icon.equals("mods") ? 1 : 0);
                q.quad(i, x, y, x + s.iconSize, y + s.iconSize, 0, 0, i.width(), i.height(), WHITE, null);
            } else label(q, s, ms);
        }
        // the logo is 256 by 44 of a picture of 256 by 64, the line under it 128 by 14 of 128 by 16
        q.quad(logo, width / 2 - 128, 30, width / 2 + 128, 74, 0, 0, logo.width(), logo.height() * 44 / 64f, WHITE, null);
        q.quad(edition, width / 2 - 64, 67, width / 2 + 64, 81, 0, 0, edition.width(), edition.height() * 14 / 16f, WHITE, null);
        line(q, ms);
        if (note != null) font.write(q, note, width / 2 - font.width(note) / 2, height - 20, GRAY, null);
        for (int i = 0; i < top.size(); i++) font.write(q, top.get(i)[1], width / 2 - font.width(top.get(i)[1]) / 2, 4 + i * 10, Integer.parseUnsignedInt(top.get(i)[0], 16), null);
        for (int i = 0; i < left.size(); i++) font.write(q, left.get(i), 2, height - (10 + i * 10), WHITE, null);
        for (int i = 0; i < right.size(); i++) font.write(q, right.get(i), width - font.width(right.get(i)), height - (10 + (i + 1) * 10), WHITE, null);
        for (Spot s : spots) if (s.holds((int) mx, (int) my) && hints.containsKey(s.id)) hint(q, s, hints.get(s.id), (int) mx, (int) my);
    }

    /** The yellow line beside the logo. */
    private void line(StartQuads q, long ms) throws IOException {
        if (splash == null) return;
        double turn = -Math.PI / 9;
        float size = (1.8f - Math.abs((float) Math.sin((ms % 1000) / 1000f * (float) (Math.PI * 2)) * 0.1f)) * 100 / (splashWidth + 32), cos = (float) Math.cos(turn) * size, sin = (float) Math.sin(turn) * size;
        font.write(q, splash, -splashWidth / 2, -8, YELLOW, new float[]{cos, sin, -sin, cos, width / 2f + 123, 69});
    }

    /** The title as it was at the last start, pixel on pixel. Only the panorama, the yellow line and the button under the mouse are of this one. */
    private void shot(StartQuads q, double mx, double my, long ms) throws IOException {
        if (shot.behind) q.quad(overlay, 0, 0, width, height, 0, 0, overlay.width(), overlay.height(), WHITE, null);
        for (int i = 0; i < pieces.size(); i++) piece(q, shot.pieces.get(i), pieces.get(i));
        for (int i = 0; i < lit.size(); i++) if (lit.get(i) != null && (spots.get(i).holds((int) mx, (int) my) || spots.get(i).id.equals(pressed))) piece(q, shot.lit.get(i), lit.get(i));
        line(q, ms);
        for (Spot s : spots) if (s.holds((int) mx, (int) my) && hints.containsKey(s.id)) hint(q, s, hints.get(s.id), (int) mx, (int) my);
    }

    private void piece(StartQuads q, StartShot.Piece p, StartAtlas.Image i) {
        float u = shot.scale;
        q.quad(i, p.x() / u, p.y() / u, (p.x() + p.w()) / u, (p.y() + p.h()) / u, 0, 0, p.w(), p.h(), WHITE, null);
    }

    /** The small dark box beside the mouse: under the button, or above it when there is no room. */
    private void hint(StartQuads q, Spot s, List<String> text, int mx, int my) throws IOException {
        int w = 0, h = text.size() * 10 - 2, x = mx + 12, y = my + 3;
        for (String l : text) w = Math.max(w, font.width(l));
        if (x + w > width - 5) x = Math.max(mx - 12 - w, 9);
        if (s.y + s.h + 3 + near(0, 0, s.h) + h + 6 <= height - 5) y += near(y, s.y, s.h);
        else y -= h + 6 + near(y, s.y + s.h, s.h);
        stretch(q, hint, x - 12, y - 12, w + 24, h + 24);
        stretch(q, hintEdge, x - 12, y - 12, w + 24, h + 24);
        for (int i = 0; i < text.size(); i++) font.write(q, text.get(i), x, y + i * 10, WHITE, null);
    }

    private static int near(int mouse, int edge, int h) {
        float t = (float) Math.min(Math.abs(mouse - edge), h) / h;
        return Math.round(h - 3 + t * (5 - (h - 3)));
    }

    /** The name of a button, in its middle; a name that is too long moves to and fro. */
    private void label(StartQuads q, Spot s, long ms) throws IOException {
        int x0 = s.x + 2, x1 = s.x + s.w - 2, wide = font.width(s.text), y = (s.y + s.y + s.h - 9) / 2 + 1, color = s.active ? WHITE : GRAY;
        if (wide <= x1 - x0) {
            int middle = Math.clamp((x0 + x1) / 2, x0 + wide / 2, x1 - wide / 2);
            font.write(q, s.text, middle - wide / 2, y, color, null);
            return;
        }
        int more = wide - (x1 - x0);
        double at = Math.sin(Math.PI / 2 * Math.cos(Math.PI * 2 * (ms / 1000.0) / Math.max(more * 0.5, 3))) / 2 + 0.5;
        q.cut(x0, x1);
        font.write(q, s.text, x0 - (int) (at * more), y, color, null);
        q.uncut();
    }

    private static void stretch(StartQuads q, Frame f, int x, int y, int w, int h) {
        if (!f.slices || w == f.width && h == f.height) {
            q.quad(f.i, x, y, x + w, y + h, 0, 0, f.i.width(), f.i.height(), WHITE, null);
            return;
        }
        int l = Math.min(f.left, w / 2), r = Math.min(f.right, w / 2), t = Math.min(f.top, h / 2), b = Math.min(f.bottom, h / 2);
        if (h == f.height) t = b = 0;
        if (w == f.width) l = r = 0;
        int[] xs = {0, l, w - r, w}, ys = {0, t, h - b, h}, us = {0, l, f.width - r, f.width}, vs = {0, t, f.height - b, f.height};
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) {
            int pw = xs[i + 1] - xs[i], ph = ys[j + 1] - ys[j], uw = us[i + 1] - us[i], vh = vs[j + 1] - vs[j];
            if (pw <= 0 || ph <= 0 || uw <= 0 || vh <= 0) continue;
            boolean corner = i != 1 && j != 1 || f.stretch;
            for (int px = 0; px < pw; px += corner ? pw : uw) for (int py = 0; py < ph; py += corner ? ph : vh) {
                int dw = corner ? pw : Math.min(uw, pw - px), dh = corner ? ph : Math.min(vh, ph - py);
                float su = f.i.width() / (float) f.width, sv = f.i.height() / (float) f.height;
                q.quad(f.i, x + xs[i] + px, y + ys[j] + py, x + xs[i] + px + dw, y + ys[j] + py + dh, us[i] * su, vs[j] * sv, (us[i] + (corner ? uw : dw)) * su, (vs[j] + (corner ? vh : dh)) * sv, WHITE, null);
            }
        }
    }
}
