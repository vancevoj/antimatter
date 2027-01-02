package rip.antimatter.early;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The benchmark in the look of {@link Glow}: its tests with their graphs, what the computer is, and the line that shows how far a run is.
 * The page in the game and the picture one can share are drawn by the same code. {@code plain}: without the look, for whoever has it off.
 */
public final class GlowBench {
    /** One test. {@code usual} and {@code peaks}: the mean and the longest frame of every column of its graph, in milliseconds. */
    public static final class Row {
        private final String name;
        private final boolean shaders;
        private final double fps;
        private final double low;
        private final float[] usual;
        private final float[] peaks;

        public Row(String name, boolean shaders, double fps, double low, float[] usual, float[] peaks) {
            this.name = name;
            this.shaders = shaders;
            this.fps = fps;
            this.low = low;
            this.usual = usual;
            this.peaks = peaks;
        }

        public String name() { return name; }
        public boolean shaders() { return shaders; }
        public double fps() { return fps; }
        public double low() { return low; }
        public float[] usual() { return usual; }
        public float[] peaks() { return peaks; }

        @Override public boolean equals(Object value) {
            if (value == this) return true;
            if (!(value instanceof Row)) return false;
            Row that = (Row) value;
            return java.util.Objects.equals(this.name, that.name)
                    && this.shaders == that.shaders
                    && java.util.Objects.equals(this.fps, that.fps)
                    && java.util.Objects.equals(this.low, that.low)
                    && java.util.Objects.equals(this.usual, that.usual)
                    && java.util.Objects.equals(this.peaks, that.peaks);
        }

        @Override public int hashCode() {
            return java.util.Objects.hash(this.name, this.shaders, this.fps, this.low, this.usual, this.peaks);
        }

    }

    private GlowBench() {
    }

    private static void say(Glow.Canvas c, String s, float x, float y, float scale, float alpha, float glow, boolean plain) {
        if (plain) {
            c.text(s, x + scale, y + scale, scale, (int) (alpha * 255) << 24 | 0x202020);
            c.text(s, x, y, scale, (int) (alpha * 255) << 24 | 0xFFFFFF);
        } else Glow.text(c, s, x, y, scale, alpha, glow);
    }

    private static void right(Glow.Canvas c, String s, float x, float y, float scale, float alpha, float glow, boolean plain) {
        say(c, s, x - c.width(s) * scale, y, scale, alpha, glow, plain);
    }

    /** 1,234 from a thousand on, one digit behind the point below ten. */
    public static String number(double v) {
        return v <= 0 ? "0" : v < 9.95 ? String.format(Locale.ROOT, "%.1f", v) : String.format(Locale.ROOT, "%,d", Math.round(v));
    }

    /** Room for the numbers at the right end: 1% low, and the average before it. */
    private static float column(float k) {
        return 52 * k;
    }

    /** What stands over the columns. {@code k}: how large the words are. */
    public static void head(Glow.Canvas c, float x, float y, float w, float k, boolean plain) {
        float r = x + w, col = column(k);
        say(c, "Test", x, y, k, .5f, 0, plain);
        right(c, "1% Low", r, y, k, .5f, 0, plain);
        right(c, "FPS", r - col, y, k, .5f, 0, plain);
        float gx = graph(x, w), gw = r - 2 * col - 10 * k - gx;
        if (gw > 70 * k) say(c, "Frame Times", gx, y, k, .5f, 0, plain);
    }

    private static float graph(float x, float w) {
        return x + Math.min(w * .34f, 190);
    }

    /** One line for each test. */
    public static void rows(Glow.Canvas c, List<Row> rows, float x, float y, float w, float h, float k, boolean plain) {
        float r = x + w, col = column(k), t = Glow.line(c), gx = graph(x, w), gw = r - 2 * col - 10 * k - gx, big = h >= 24 * k ? 2 * k : h >= 17 * k ? 1.5f * k : k;
        boolean both = false;   // some with, some without shaders: then every line says which
        for (Row row : rows) {
            both |= row.shaders != rows.get(0).shaders;
            big = Math.min(big, (col - 5) / c.width(number(row.fps)));
        }
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            float top = y + i * h, mid = top + h / 2;
            if (plain) Glow.box(c, x, top, r, top + t, 0x33FFFFFF);
            else c.quad(x, top, r, top + t, Glow.white(.26f), Glow.white(.05f), Glow.white(.26f), Glow.white(.05f));
            boolean two = both && h >= 20 * k;
            float room = gx - x - 6;
            String name = Glow.cut(c, both && !two && row.shaders ? row.name + ", Shaders" : row.name, room / k);
            say(c, name, x, mid - (two ? 9 : 4) * k, k, 1, .5f, plain);
            if (two) say(c, row.shaders ? "With Shaders" : "Without Shaders", x, mid + 1 * k, k, .5f, 0, plain);
            right(c, number(row.fps), r - col, mid - 4 * big, big, 1, 1, plain);
            right(c, number(row.low), r, mid - 4 * k, k, .8f, 0, plain);
            if (gw > 30) graph(c, row, gx, top + 3 * k, gw, h - 6 * k, plain);
        }
    }

    /** Every graph is measured by its own usual frame, which fills a third of it. Frames that took far longer light up. */
    private static void graph(Glow.Canvas c, Row row, float x, float y, float w, float h, boolean plain) {
        float t = Glow.line(c), foot = y + h;
        Glow.box(c, x, foot, x + w, foot + t, Glow.white(.28f));
        double[] all = new double[row.usual.length];
        int n = 0;
        for (float v : row.usual) if (v > 0) all[n++] = v;
        if (n == 0) return;
        Arrays.sort(all, 0, n);
        float usual = (float) all[n / 2], top = 3 * usual;
        int columns = Math.min(row.usual.length, Math.max(24, (int) (w / 1.5f)));
        float step = w / columns, gap = Math.min(step * .3f, .5f);
        for (int i = 0; i < columns; i++) {
            float u = 0, p = 0;
            for (int k = i * row.usual.length / columns; k < Math.max(i * row.usual.length / columns + 1, (i + 1) * row.usual.length / columns); k++) {
                u = Math.max(u, row.usual[k]);
                p = Math.max(p, row.peaks[k]);
            }
            if (u <= 0) continue;
            float a = x + i * step, b = a + step - gap, hu = h * Math.min(1, u / top), hp = h * Math.min(1, p / top);
            boolean slow = p > 2.5f * usual && p - usual > 2;
            if (slow && !plain) {
                c.quad(a - 3, foot - hp, a, foot, Glow.white(0), Glow.white(.22f), Glow.white(0), Glow.white(.06f));
                c.quad(b, foot - hp, b + 3, foot, Glow.white(.22f), Glow.white(0), Glow.white(.06f), Glow.white(0));
            }
            float high = slow ? .95f : .34f;
            if (hp > hu) c.quad(a, foot - hp, b, foot - hu, Glow.white(high), Glow.white(high), Glow.white(slow ? .7f : .2f), Glow.white(slow ? .7f : .2f));
            c.quad(a, foot - hu, b, foot, Glow.white(.74f), Glow.white(.74f), Glow.white(.16f), Glow.white(.16f));
        }
    }

    /** What the computer is and how the game was set, in columns: the name grey, the value white. Returns how high it is. */
    public static float facts(Glow.Canvas c, List<String[]> facts, float x, float y, float w, int columns, float k, boolean plain) {
        int lines = ((facts.size() + columns - 1) / columns);
        float cw = (w - (columns - 1) * 14 * k) / columns, h = 11 * k;
        for (int i = 0; i < facts.size(); i++) {
            float a = x + i / lines * (cw + 14 * k), b = y + i % lines * h;
            String name = facts.get(i)[0], value = facts.get(i)[1];
            say(c, name, a, b, k, .5f, 0, plain);
            float room = cw - (c.width(name) + 6) * k;
            right(c, Glow.cut(c, value, room / k), a + cw, b, k, .92f, 0, plain);
        }
        return lines * h;
    }

    /** What a run will do, before it does it: a line for every test, with what it is about. */
    public static float tests(Glow.Canvas c, List<String[]> tests, float x, float y, float w, float h, boolean plain) {
        float t = Glow.line(c);
        for (int i = 0; i < tests.size(); i++) {
            float top = y + i * h;
            if (plain) Glow.box(c, x, top, x + w, top + t, 0x33FFFFFF);
            else {
                c.quad(x, top, x + w, top + t, Glow.white(.2f), Glow.white(.05f), Glow.white(.2f), Glow.white(.05f));
            }
            say(c, tests.get(i)[0], x, top + (h - 8) / 2 + .5f, 1, 1, .5f, plain);
            String about = tests.get(i)[1];
            right(c, about, x + w, top + (h - 8) / 2 + .5f, 1, .55f, 0, plain);
        }
        Glow.box(c, x, y + tests.size() * h, x + w, y + tests.size() * h + t, plain ? 0x33FFFFFF : Glow.white(.1f));
        return tests.size() * h;
    }

    /** Words in lines of at most {@code w} units. */
    public static List<String> lines(Glow.Canvas c, String s, float w) {
        return lines(c::width, s, w);
    }

    public static List<String> lines(java.util.function.ToIntFunction<String> width, String words, float w) {
        String s = Say.t(words);
        java.util.ArrayList<String> out = new java.util.ArrayList<String>();
        for (String part : s.split("\n", -1)) {
            String line = "";
            for (String word : part.split(" ")) {
                String next = line.isEmpty() ? word : line + " " + word;
                if (!line.isEmpty() && width.applyAsInt(next) > w) {
                    out.add(line);
                    line = word;
                } else line = next;
            }
            out.add(line);
        }
        return out;
    }

    /** Lines below each other. Returns how high they are. */
    public static float words(Glow.Canvas c, List<String> lines, float x, float y, float alpha, boolean plain) {
        for (int i = 0; i < lines.size(); i++) say(c, lines.get(i), x, y + i * 10, 1, alpha, 0, plain);
        return lines.size() * 10;
    }

    public static void title(Glow.Canvas c, String s, float m, float y, float scale, boolean plain) {
        say(c, s, m - c.width(s) * scale / 2, y, scale, 1, 1, plain);
    }

    /** How far a run is, over the world. Without words it is two rectangles: that is all there is while something is measured. */
    public static void progress(Glow.Canvas c, String words, float part, float w) {
        float half = 80, m = w / 2, y = 18, t = Math.max(1, Glow.line(c)), at = m - half + 2 * half * Old.clamp(part, 0, 1);
        if (words != null) {
            float tw = c.width(words) / 2f;
            Glow.box(c, m - Math.max(half, tw) - 6, 3, m + Math.max(half, tw) + 6, y + t + 4, Glow.ink(.6f));
            Glow.text(c, words, m - tw, 7, 1, .95f, .4f);
        }
        Glow.box(c, m - half, y, m + half, y + t, Glow.white(.2f));
        Glow.box(c, m - half, y, at, y + t, Glow.white(.95f));
    }

    /** The same on a page of its own, with light that runs along it while nobody knows how long something takes. {@code part} below 0. */
    public static void busy(Glow.Canvas c, float x, float y, float w, float part, boolean plain) {
        float t = 1.5f;
        Glow.box(c, x, y, x + w, y + t, Glow.white(.16f));
        if (part >= 0) {
            float at = x + w * Math.min(1, part);
            if (!plain) Glow.halo(c, x, y, at, y + t, 6, .25f);
            Glow.box(c, x, y, at, y + t, Glow.white(1));
            return;
        }
        float l = w * .22f, a = x - l + (w + l) * (float) (Glow.seconds() * .6 % 1), from = Math.max(x, a), to = Math.min(x + w, a + l);
        if (to > from) c.quad(from, y, to, y + t, Glow.white(from > x ? 0 : .5f), Glow.white(1), Glow.white(from > x ? 0 : .5f), Glow.white(1));
    }

    // ---- the picture to share

    /** Interface units of the picture. */
    public static final int CARD = 540;

    public static int cardHeight(int rows, int facts) {
        return Math.max(300, 62 + rows * 32 + 16 + ((facts + 1) / 2) * 11 + 70);
    }

    /** All but the logo, which has its place {@link #LOGO} units wide at the left of the last line. */
    public static final int LOGO = 26;

    public static float card(Glow.Canvas c, String title, String line, List<Row> rows, List<String[]> facts, String last, String site) {
        int h = cardHeight(rows.size(), facts.size());
        float x = 24, w = CARD - 48;
        Glow.box(c, 0, 0, CARD, h, 0xFF050507);
        c.quad(0, 0, CARD, 120, Glow.white(.055f), Glow.white(0), Glow.white(0), Glow.white(0));
        Glow.edge(c, 6, 6, CARD - 12, h - 12, .16f, 0);
        Glow.text(c, title, x, 21, 2, 1, 1);
        Glow.text(c, line, CARD - 24 - c.width(line), 28, 1, .55f, 0);
        head(c, x, 48, w, 1, false);
        rows(c, rows, x, 60, w, 32, 1, false);
        float y = 60 + rows.size() * 32;
        c.quad(x, y, x + w, y + Glow.line(c), Glow.white(.26f), Glow.white(.05f), Glow.white(.26f), Glow.white(.05f));
        facts(c, facts, x, y + 12, w, 2, 1, false);
        float foot = h - 56;
        c.quad(x, foot, x + w * .5f, foot + Glow.line(c), Glow.white(0), Glow.white(.45f), Glow.white(0), Glow.white(.45f));
        c.quad(x + w * .5f, foot, x + w, foot + Glow.line(c), Glow.white(.45f), Glow.white(0), Glow.white(.45f), Glow.white(0));
        Glow.text(c, "Antimatter", x + LOGO + 9, foot + 14, 1.5f, 1, 1);
        Glow.text(c, site, x + LOGO + 9, foot + 29, 1, .55f, 0);
        Glow.text(c, last, CARD - 24 - c.width(last), foot + 21, 1, .8f, 0);
        return foot + 12;
    }
}
