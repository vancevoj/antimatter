package rip.antimatter.early;

import java.util.function.IntConsumer;

/**
 * The row in which the color of the menus is chosen ({@link Tint}): some ready ones to click, and a field for any other. The early menu and the game's own draw and ask the same one.
 * What is typed counts as soon as it is a color. Render thread.
 */
public final class ColorRow {
    public static final int WIDTH = 310;
    public static final String NAME = "Color";
    public static final String HELP = "The color of Antimatter's menus, its loading screen and Stats. Click one, or type any hex code into the field. White is the standard.";
    private static final float FIRST = 72, SWATCH = 11, STEP = 17, FIELD = 62;
    // as GLFW counts them
    private static final int ENTER = 257, PAD_ENTER = 335, BACK = 259, DELETE = 261, RIGHT = 262, LEFT = 263;

    private final Glow.State state = new Glow.State(), field = new Glow.State();
    private final StringBuilder typed = new StringBuilder();
    private final IntConsumer chosen;
    private boolean typing;
    /** All of it is marked: the next digit takes its place. */
    private boolean marked;

    public ColorRow(IntConsumer chosen) {
        this.chosen = chosen;
    }

    /** Which of the ready ones is at this place of the row, -1: none. */
    static int at(float dx) {
        int i = (int) Math.floor((dx - FIRST + (STEP - SWATCH) / 2) / STEP);
        return i >= 0 && i < Tint.READY.length ? i : -1;
    }

    static boolean inField(float dx, float w) {
        return dx >= w - FIELD - 4;
    }

    public boolean typing() {
        return typing;
    }

    /** What the field shows, without its sign. */
    String shown() {
        return typing ? typed.toString() : Tint.name(Tint.get());
    }

    /** {@code dx}, {@code dy}: the pointer in the row; outside of it when it is not there. {@code focused}: the keyboard is on the row. */
    public void draw(Glow.Canvas c, float x, float y, float w, float h, float dx, float dy, boolean focused) {
        boolean here = dx >= 0 && dx < w && dy >= 0 && dy < h, edit = typing || here && inField(dx, w);
        int over = here ? at(dx) : -1;
        float t = Glow.line(c), m = y + h / 2;
        Glow.settle(state, true, here || focused, 0);
        Glow.box(c, x, y, x + w, y + h, Glow.ink(.62f));
        Glow.edge(c, x, y, w, h, .17f + .25f * state.hover, .75f);
        Glow.sign(c, "drop", x + 6, y + (h - 11) / 2, 1, .8f, state);
        Glow.label(c, NAME, x + 22, y + (h - 8) / 2, FIRST - 28, .62f + .38f * state.hover, 0);
        for (int i = 0; i < Tint.READY.length; i++) {
            float sx = x + FIRST + STEP * i, sy = m - SWATCH / 2;
            boolean on = Tint.READY[i] == Tint.get();
            if (on || i == over) around(c, sx - 2, sy - 2, SWATCH + 4, t, Glow.white(on ? 1 : .5f));
            Tint.exact = true;
            Glow.box(c, sx, sy, sx + SWATCH, sy + SWATCH, 0xFF000000 | Tint.READY[i]);
            Tint.exact = false;
        }
        float fx = x + w - FIELD - 3, fh = Math.min(14, h - 4), fy = m - fh / 2;
        Glow.settle(field, false, edit, 0);
        Glow.box(c, fx, fy, fx + FIELD, fy + fh, Glow.ink(.9f));
        Glow.edge(c, fx, fy, FIELD, fh, .2f + .55f * field.hover, .7f);
        String s = shown();
        float tx = fx + 6, ty = m - 4, from = tx + c.width("#") + 1;
        if (typing && marked && !s.isEmpty()) Glow.box(c, from - 1, ty - 1, from + c.width(s), ty + 9, Glow.white(.3f));
        Glow.text(c, "#", tx, ty, 1, .5f, 0);
        Glow.text(c, s, from, ty, 1, typing && Tint.of(s) < 0 ? .7f : 1, 0);
        if (typing && !marked && System.nanoTime() / 300_000_000L % 2 == 0) Glow.box(c, from + c.width(s), ty - 1, from + c.width(s) + Math.max(t, 1), ty + 9, Glow.white(.9f));
    }

    private static void around(Glow.Canvas c, float x, float y, float size, float t, int argb) {
        Glow.box(c, x, y, x + size, y + t, argb);
        Glow.box(c, x, y + size - t, x + size, y + size, argb);
        Glow.box(c, x, y + t, x + t, y + size - t, argb);
        Glow.box(c, x + size - t, y + t, x + size, y + size - t, argb);
    }

    private void take(int rgb) {
        if (rgb != Tint.get()) chosen.accept(rgb);
    }

    /** True if there was something to click. */
    public boolean click(float dx, float w) {
        if (inField(dx, w)) {
            if (typing) marked = false;
            else begin();
            return true;
        }
        leave();
        int i = at(dx);
        if (i < 0) return false;
        take(Tint.READY[i]);
        return true;
    }

    private void begin() {
        typed.setLength(0);
        typed.append(Tint.name(Tint.get()));
        typing = marked = true;
    }

    /** Somebody else has the keyboard now. Three digits are a color too; what is none is forgotten. */
    public void leave() {
        if (typing) done();
    }

    private void done() {
        typing = marked = false;
        int rgb = Tint.of(typed.toString());
        if (rgb >= 0) take(rgb);
    }

    private void changed() {
        marked = false;
        if (typed.length() == 6) take(Tint.of(typed.toString()));
    }

    public boolean type(int letter) {
        if (letter == '#') {   // it is there already
            if (!typing) begin();
            return true;
        }
        if (letter > 'f' || Character.digit(letter, 16) < 0) return typing;
        if (!typing) begin();
        if (marked) typed.setLength(0);
        if (typed.length() < 6) typed.append(Character.toUpperCase((char) letter));
        changed();
        return true;
    }

    public boolean paste(String s) {
        int rgb = Tint.of(s);
        if (rgb < 0) return typing;
        typing = true;
        typed.setLength(0);
        typed.append(Tint.name(rgb));
        changed();
        return true;
    }

    /** What a copy takes. */
    public String copy() {
        return "#" + Tint.name(Tint.get());
    }

    public boolean key(int key) {
        switch (key) {
            case ENTER:
            case PAD_ENTER:
                if (typing) done();
                else begin();
                return true;
            case BACK:
            case DELETE:
                if (!typing) return false;
                typed.setLength(marked ? 0 : Math.max(0, typed.length() - 1));
                marked = false;
                return true;
            case LEFT:
            case RIGHT:
                if (typing) {
                    marked = false;
                    return true;
                }
                int n = Tint.READY.length, i = 0;
                while (i < n && Tint.READY[i] != Tint.get()) i++;
                take(Tint.READY[i == n ? 0 : Math.floorMod(i + (key == RIGHT ? 1 : -1), n)]);
                return true;
            default:
                return false;
        }
    }
}
