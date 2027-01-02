package rip.antimatter.early;

import java.util.Locale;

/**
 * The color of Antimatter's own menus. Everything they draw is white light on black ({@link Glow}), and whoever puts it on the screen asks here what white looks like: a grey becomes that
 * much of the color, black stays black, and what has a color of its own keeps it. White changes nothing at all. Any thread.
 */
public final class Tint {
    public static final String KEY = "theme.color";
    public static final int WHITE = 0xFFFFFF;
    /** The ready ones, in the order of the row. */
    public static final int[] READY = {WHITE, 0x8FD8FF, 0x4D94FF, 0xA47BFF, 0xFF7AC6, 0xFF5A5A, 0xFF9B42, 0xFFD94F, 0x6FE07A, 0x3FE0C5};
    private static volatile int chosen = WHITE, light = WHITE, words = WHITE;
    /** While a color itself is shown, white too. Render thread. */
    static boolean exact;

    private Tint() {
    }

    public static void set(int rgb) {
        rgb &= WHITE;
        light = atLeast(rgb, .07);
        words = atLeast(rgb, .32);
        chosen = rgb;
    }

    /** As the settings file has it; nothing and nonsense are white. */
    public static void saved(String value) {
        int rgb = of(value);
        set(rgb < 0 ? WHITE : rgb);
    }

    public static int get() {
        return chosen;
    }

    /** What somebody typed: three or six digits, with or without a sign before them. -1: no color. */
    public static int of(String s) {
        if (s == null) return -1;
        s = s.strip().toLowerCase(Locale.ROOT);
        s = s.startsWith("#") ? s.substring(1) : s.startsWith("0x") ? s.substring(2) : s;
        if (s.length() != 3 && s.length() != 6) return -1;
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            int d = Character.digit(s.charAt(i), 16);
            if (d < 0 || s.charAt(i) > 'f') return -1;
            n = s.length() == 3 ? n << 8 | d * 17 : n << 4 | d;
        }
        return n;
    }

    public static String name(int rgb) {
        return String.format(Locale.ROOT, "%06X", rgb & WHITE);
    }

    /** What lies behind it is black. So dark a color gets as much white as it needs to be seen, or to be read. */
    private static int atLeast(int rgb, double bright) {
        for (int i = 0; i <= 32; i++) {
            int r = part(rgb >> 16 & 255, i), g = part(rgb >> 8 & 255, i), b = part(rgb & 255, i);
            if (.2126 * linear(r) + .7152 * linear(g) + .0722 * linear(b) >= bright) return r << 16 | g << 8 | b;
        }
        return WHITE;
    }

    private static int part(int c, int i) {
        return c + (255 - c) * i / 32;
    }

    private static double linear(int c) {
        double v = c / 255.0;
        return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4);
    }

    /** ARGB of something that shines. */
    public static int light(int argb) {
        return chosen == WHITE || exact ? argb : dyed(argb, light);
    }

    /** ARGB of something to read. */
    public static int words(int argb) {
        return chosen == WHITE || exact ? argb : dyed(argb, words);
    }

    private static int dyed(int argb, int color) {
        int r = argb >> 16 & 255, g = argb >> 8 & 255, b = argb & 255, most = Math.max(r, Math.max(g, b));
        if (most - Math.min(r, Math.min(g, b)) > 24) return argb;
        return argb & 0xFF000000 | (color >> 16 & 255) * most / 255 << 16 | (color >> 8 & 255) * most / 255 << 8 | (color & 255) * most / 255;
    }
}
