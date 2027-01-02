package rip.antimatter.early;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/**
 * Layout and widgets of the early menus, with the same arithmetic as the game's {@code GridLayout},
 * {@code LinearLayout}, {@code FrameLayout}, {@code HeaderAndFooterLayout}, {@code Button},
 * {@code AbstractSliderButton} and {@code AbstractSelectionList} (positions, sprites, colours, scrolling), so the
 * early screens line up with the real ones they hand over to.
 */
final class NavUi {
    private NavUi() {
    }

    static final int WHITE = 0xFFFFFF, GREY = 0xA0A0A0;

    // ---------------------------------------------------------------- layout

    abstract static class El {
        int x, y, w, h;

        void setX(int v) {
            x = v;
        }

        void setY(int v) {
            y = v;
        }

        void arrange() {
        }

        void widgets(Consumer<W> out) {
        }
    }

    static final class Cell {
        final El el;
        int row, col, pl, pt, pr, pb;
        float ax, ay;

        Cell(El el) {
            this.el = el;
        }

        Cell pad(int l, int t, int r, int b) {
            pl = l;
            pt = t;
            pr = r;
            pb = b;
            return this;
        }

        Cell align(float x, float y) {
            ax = x;
            ay = y;
            return this;
        }

        int width() {
            return el.w + pl + pr;
        }

        int height() {
            return el.h + pt + pb;
        }

        /** AbstractLayout.ChildContainer: x truncated, y rounded. */
        void place(int px, int pw, int py, int ph) {
            el.setX(px + (int) lerp(ax, pl, pw - el.w - pr));
            el.setY(py + Math.round(lerp(ay, pt, ph - el.h - pb)));
        }
    }

    static float lerp(float d, float a, float b) {
        return a + d * (b - a);
    }

    /** Moves a laid-out element and everything in it. */
    abstract static class Box extends El {
        final List<Cell> cells = new ArrayList<>();

        @Override
        void setX(int v) {
            for (Cell c : cells) {
                c.el.setX(c.el.x + (v - x));
            }
            x = v;
        }

        @Override
        void setY(int v) {
            for (Cell c : cells) {
                c.el.setY(c.el.y + (v - y));
            }
            y = v;
        }

        @Override
        void widgets(Consumer<W> out) {
            for (Cell c : cells) {
                if (c.el instanceof W) {
                    W wd = (W) c.el;
                    out.accept(wd);
                }
                c.el.widgets(out);
            }
        }
    }

    /** GridLayout (and LinearLayout, a one-row or one-column grid). */
    static final class Grid extends Box {
        int rowSp, colSp;
        private final boolean vertical;
        private int next;
        Cell defaults = new Cell(null);

        Grid(boolean vertical, int spacing) {
            this.vertical = vertical;
            if (vertical) {
                rowSp = spacing;
            } else {
                colSp = spacing;
            }
        }

        static Grid vertical(int spacing) {
            return new Grid(true, spacing);
        }

        static Grid horizontal(int spacing) {
            return new Grid(false, spacing);
        }

        Cell add(El e) {
            Cell c = new Cell(e).pad(defaults.pl, defaults.pt, defaults.pr, defaults.pb).align(defaults.ax, defaults.ay);
            if (vertical) {
                c.row = next++;
            } else {
                c.col = next++;
            }
            cells.add(c);
            return c;
        }

        Cell add(El e, int row, int col) {
            Cell c = new Cell(e).pad(defaults.pl, defaults.pt, defaults.pr, defaults.pb).align(defaults.ax, defaults.ay);
            c.row = row;
            c.col = col;
            cells.add(c);
            return c;
        }

        @Override
        void arrange() {
            int rows = 0, cols = 0;
            for (Cell c : cells) {
                c.el.arrange();
                rows = Math.max(rows, c.row);
                cols = Math.max(cols, c.col);
            }
            int[] cw = new int[cols + 1], rh = new int[rows + 1];
            for (Cell c : cells) {
                rh[c.row] = Math.max(rh[c.row], c.height());
                cw[c.col] = Math.max(cw[c.col], c.width());
            }
            int[] cx = new int[cols + 1], ry = new int[rows + 1];
            for (int i = 1; i <= cols; i++) {
                cx[i] = cx[i - 1] + cw[i - 1] + colSp;
            }
            for (int i = 1; i <= rows; i++) {
                ry[i] = ry[i - 1] + rh[i - 1] + rowSp;
            }
            for (Cell c : cells) {
                c.place(x + cx[c.col], cw[c.col], y + ry[c.row], rh[c.row]);
            }
            w = cx[cols] + cw[cols];
            h = ry[rows] + rh[rows];
        }
    }

    /** FrameLayout: children aligned in the larger of the minimum size and the biggest child (centre by default). */
    static final class Frame extends Box {
        int minW, minH;

        Cell add(El e) {
            Cell c = new Cell(e).align(0.5f, 0.5f);
            cells.add(c);
            return c;
        }

        @Override
        void arrange() {
            int fw = minW, fh = minH;
            for (Cell c : cells) {
                c.el.arrange();
                fw = Math.max(fw, c.width());
                fh = Math.max(fh, c.height());
            }
            for (Cell c : cells) {
                c.place(x, fw, y, fh);
            }
            w = fw;
            h = fh;
        }
    }

    /** EqualSpacingLayout, horizontal: children spread over a fixed width with equal gaps. */
    static final class Spread extends Box {
        Spread(int w, int h) {
            this.w = w;
            this.h = h;
        }

        void add(El e) {
            cells.add(new Cell(e));
        }

        @Override
        void arrange() {
            int sum = 0;
            for (Cell c : cells) {
                c.el.arrange();
                sum += c.el.w;
            }
            int gaps = Math.max(1, cells.size() - 1);
            float gap = (float) (w - sum) / gaps;
            float px = x;
            for (Cell c : cells) {
                c.el.setX(Math.round(px));
                c.el.setY(y + (h - c.el.h) / 2);
                px += c.el.w + gap;
            }
        }
    }

    static final class Spacer extends El {
        Spacer(int w, int h) {
            this.w = w;
            this.h = h;
        }
    }

    /** HeaderAndFooterLayout: header and footer frames, contents 30 below the header or bottom-aligned if taller. */
    static final class HeaderFooter {
        final Frame header = new Frame(), footer = new Frame(), contents = new Frame();
        int headerH, footerH;

        HeaderFooter(int headerH, int footerH) {
            this.headerH = headerH;
            this.footerH = footerH;
        }

        void arrange(int sw, int sh) {
            header.minW = sw;
            header.minH = headerH;
            header.x = 0;
            header.y = 0;
            header.arrange();
            footer.minW = sw;
            footer.minH = footerH;
            footer.x = 0;
            footer.y = 0;
            footer.arrange();
            footer.setY(sh - footerH);
            contents.minW = sw;
            contents.x = 0;
            contents.y = 0;
            contents.arrange();
            contents.setX(0);
            contents.setY(Math.min(headerH + 30, sh - footerH - contents.h));
        }

        int contentHeight(int sh) {
            return sh - headerH - footerH;
        }

        void widgets(Consumer<W> out) {
            header.widgets(out);
            contents.widgets(out);
            footer.widgets(out);
        }
    }

    // ---------------------------------------------------------------- widgets

    abstract static class W extends El {
        boolean active = true, visible = true;
        String help;

        void inRow(int left, int top) {
            x = left;
            y = top;
        }

        void render(NavGui g, int mx, int my) {
        }

        boolean over(double mx, double my) {
            return visible && mx >= x && my >= y && mx < x + w && my < y + h;
        }

        boolean click(double mx, double my, int button) {
            return false;
        }

        boolean release(double mx, double my, int button) {
            return false;
        }

        boolean drag(double mx, double my, int button, double dx, double dy) {
            return false;
        }

        boolean scroll(double mx, double my, double dy) {
            return false;
        }

        boolean key(int key, int mods) {
            return false;
        }

        boolean chr(int cp) {
            return false;
        }
    }

    /** StringWidget: one line of text, white with a shadow. */
    static class Label extends W {
        final Supplier<String> text;
        final int color;
        final NavFont font;

        Label(NavFont font, Supplier<String> text, int color) {
            this.font = font;
            this.text = text;
            this.color = color;
            this.w = font.width(Say.t(text.get()));
            this.h = 9;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            g.text(Say.t(text.get()), x, y, 0xFF000000 | color, true);
        }
    }

    /** What Minecraft calls on and off in the language of the game. */
    private static volatile String on = "ON", off = "OFF";

    static void switches(String yes, String no) {
        on = yes;
        off = no;
    }

    /** Button: the widget/button sprites and its scrolling label (white, light grey when inactive). */
    static class Button extends W {
        Supplier<String> label;
        Consumer<Button> press;
        /** A click that runs only when the real game is ready: the button keeps a marker until then. */
        boolean queuedMark;
        /** The setting it changes, how many values that has and which one is chosen: for the look of the video screen. */
        String key;
        java.util.function.IntSupplier index = () -> 0;
        int count;
        final Glow.State light = new Glow.State();
        /** Keyboard focus at the screen's start (the onboarding screen's narrator button): drawn highlighted. */
        boolean focused;

        Button(Supplier<String> label, int w, Consumer<Button> press) {
            this.label = label;
            this.w = w;
            this.h = 20;
            this.press = press;
        }

        Button bounds(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            return this;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            if (!visible) {
                return;
            }
            boolean hov = active && (over(mx, my) || focused);
            if (g.glowing()) {
                glow(g, hov);
                if (queuedMark) {
                    Nav.queuedMarker(g, x, y, w, h);
                }
                return;
            }
            g.sprite(!active ? "widget/button_disabled" : hov ? "widget/button_highlighted" : "widget/button", x, y, w, h);
            label(g);
            if (queuedMark) {
                Nav.queuedMarker(g, x, y, w, h);
            }
        }

        /** "Name: Value" is a switch or a choice, anything else a plain button. */
        void glow(NavGui g, boolean hot) {
            String all = label.get(), sign = GlowSigns.of(key);
            int cut = all.indexOf(": ");
            if (key == null || cut < 0) {
                Glow.button(g.light, light, x, y, w, h, all, active, hot);
                return;
            }
            String name = all.substring(0, cut), v = all.substring(cut + 2);
            boolean yes = v.equalsIgnoreCase("on") || v.equals(on);
            if (yes || v.equalsIgnoreCase("off") || v.equals(off)) {
                if (count <= 2) {
                    Glow.toggle(g.light, light, x, y, w, h, name, sign, yes, active, hot, w > 150);
                    return;
                }
            }
            Glow.choice(g.light, light, x, y, w, h, name, v, sign, index.getAsInt(), count, active, hot, w > 150);
        }

        void label(NavGui g) {
            g.scrollingText(Say.t(label.get()), x + 2, y, x + w - 2, y + h, 0xFF000000 | (active ? WHITE : GREY));
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (button == 0 && active && over(mx, my)) {
                Instant.click(); // AbstractButton: the click sound on press
                if (press != null) {
                    press.accept(this);
                }
                return true;
            }
            return false;
        }
    }

    /** SpriteIconButton.TextAndIcon: a button with its label left of a 15 x 15 icon at its right end. */
    static final class IconTextButton extends Button {
        final String icon;

        IconTextButton(Supplier<String> label, int w, String icon, Consumer<Button> press) {
            super(label, w, press);
            this.icon = icon;
        }

        @Override
        void label(NavGui g) {
            g.scrollingText(Say.t(label.get()), x + w / 2, x + 2, y, x + w - 15 - 4, y + h, 0xFF000000 | (active ? WHITE : GREY));
        }

        @Override
        void render(NavGui g, int mx, int my) {
            super.render(g, mx, my);
            if (visible) {
                g.sprite(icon, x + w - 15 - 2, y + h / 2 - 15 / 2, 15, 15);
            }
        }
    }

    /**
     * FocusableTextWidget (a centred MultiLineTextWidget with its border always shown): the text split to the width,
     * a black box one pixel short on the left, a grey outline (white when focused).
     */
    static final class TextBox extends W {
        final List<String> lines;
        final NavFont font;

        TextBox(NavFont font, String text, int maxWidth) {
            this.font = font;
            this.lines = font.split(text, maxWidth);
            int mw = 0;
            for (String l : lines) {
                mw = Math.max(mw, font.width(l));
            }
            this.w = mw;
            this.h = lines.size() * 9;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            int i = x - 4, j = y - 4, k = w + 8, l = h + 8, c = 0xFFA0A0A0;
            g.fill(i + 1, j, i + k, j + l, 0xFF000000);
            g.fill(i, j, i + k, j + 1, c);
            g.fill(i, j + l - 1, i + k, j + l, c);
            g.fill(i, j + 1, i + 1, j + l - 1, c);
            g.fill(i + k - 1, j + 1, i + k, j + l - 1, c);
            for (int n = 0; n < lines.size(); n++) {
                g.centered(lines.get(n), x + w / 2, y + n * 9, 0xFFFFFFFF);
            }
        }
    }

    /** AbstractSliderButton: background, the 8 pixel handle, the label; clicks and drags set the value. */
    static class Slider extends W {
        final DoubleSupplier value;
        final DoubleConsumer set;
        final Supplier<String> label;
        private boolean dragging;
        String key;
        final Glow.State light = new Glow.State();

        Slider(int w, DoubleSupplier value, DoubleConsumer set, Supplier<String> label) {
            this.w = w;
            this.h = 20;
            this.value = value;
            this.set = set;
            this.label = label;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            boolean hov = active && over(mx, my);
            if (g.glowing()) {
                String all = label.get();
                int cut = all.indexOf(": ");
                Glow.slider(g.light, light, x, y, w, h, cut < 0 ? all : all.substring(0, cut), cut < 0 ? "" : all.substring(cut + 2), GlowSigns.track(key),
                        (float) value.getAsDouble(), active, hov || dragging);
                return;
            }
            g.sprite("widget/slider", x, y, w, h);
            g.sprite(hov || dragging ? "widget/slider_handle_highlighted" : "widget/slider_handle", x + (int) (value.getAsDouble() * (w - 8)), y, 8, h);
            g.scrollingText(Say.t(label.get()), x + 2, y, x + w - 2, y + h, 0xFF000000 | (active ? WHITE : GREY));
        }

        private void setFrom(double mx) {
            set.accept(Math.max(0, Math.min(1, (mx - (x + 4)) / (w - 8))));
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (button == 0 && active && over(mx, my)) {
                dragging = true;
                setFrom(mx);
                return true;
            }
            return false;
        }

        @Override
        boolean drag(double mx, double my, int button, double dx, double dy) {
            if (dragging) {
                setFrom(mx);
                return true;
            }
            return false;
        }

        @Override
        boolean release(double mx, double my, int button) {
            boolean was = dragging;
            dragging = false;
            if (was) {
                Instant.click(); // AbstractSliderButton clicks on release
            }
            return was;
        }
    }

    /** EditBox: the text field sprites, its text, a blinking cursor; typing and backspace. */
    static final class EditBox extends W {
        final NavFont font;
        final StringBuilder text = new StringBuilder();
        final String hint;
        final Glow.State light = new Glow.State();
        boolean focused;
        Runnable changed;

        EditBox(NavFont font, int x, int y, int w, int h, String hint) {
            this.font = font;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.hint = hint;
        }

        @Override
        void render(NavGui g, int mx, int my) {
            if (g.glowing()) Glow.field(g.light, light, x, y, w, h, focused || over(mx, my));
            else g.sprite(focused || over(mx, my) ? "widget/text_field_highlighted" : "widget/text_field", x, y, w, h);
            int tx = x + 4, ty = y + (h - 8) / 2;
            String s = font.clip(text.toString(), w - 8);
            if (s.isEmpty() && !focused) {
                g.text(Say.t(hint), tx, ty, 0xFF707070, true);
            } else {
                float end = g.text(s, tx, ty, 0xFFE0E0E0, true);
                if (focused && (System.nanoTime() / 300_000_000L) % 2 == 0) {
                    g.fill((int) end, ty - 1, (int) end + 1, ty + 10, 0xFFD0D0D0);
                }
            }
        }

        @Override
        boolean click(double mx, double my, int button) {
            focused = over(mx, my);
            return focused;
        }

        @Override
        boolean key(int key, int mods) {
            if (!focused) {
                return false;
            }
            if (key == 259 && text.length() > 0) { // backspace
                text.setLength(text.length() - 1);
                if (changed != null) {
                    changed.run();
                }
                return true;
            }
            return key != 256;
        }

        @Override
        boolean chr(int cp) {
            if (!focused || cp < 32) {
                return false;
            }
            text.appendCodePoint(cp);
            if (changed != null) {
                changed.run();
            }
            return true;
        }
    }

    // ---------------------------------------------------------------- lists

    abstract static class Entry {
        abstract void render(NavGui g, int index, int top, int left, int width, int height, int mx, int my, boolean hovered);

        boolean click(double mx, double my, int button) {
            return false;
        }

        boolean release(double mx, double my, int button) {
            return false;
        }

        boolean drag(double mx, double my, int button, double dx, double dy) {
            return false;
        }

        void widgets(Consumer<W> out) {
        }
    }

    /** AbstractSelectionList: list background, rows, selection box, separators and scroll bar, wheel and drag. */
    static class ListW<E extends Entry> extends W {
        final List<E> entries = new ArrayList<>();
        final int itemHeight;
        int rowWidth;
        double scroll;
        E selected;
        boolean selectable = true, focused;
        private boolean scrolling;
        long lastClick;
        E lastClicked;

        ListW(int x, int y, int w, int h, int itemHeight, int rowWidth) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.itemHeight = itemHeight;
            this.rowWidth = rowWidth;
        }

        int bottom() {
            return y + h;
        }

        int right() {
            return x + w;
        }

        int rowLeft() {
            return x + w / 2 - rowWidth / 2 + 2;
        }

        int rowTop(int i) {
            return y + 4 - (int) scroll + i * itemHeight;
        }

        int maxPosition() {
            return entries.size() * itemHeight;
        }

        int maxScroll() {
            return Math.max(0, maxPosition() - (h - 4));
        }

        int scrollbarX() {
            return x + w / 2 - rowWidth / 2 + rowWidth + 10;
        }

        void setScroll(double v) {
            scroll = Math.max(0, Math.min(maxScroll(), v));
        }

        E at(double mx, double my) {
            int half = rowWidth / 2, c = x + w / 2;
            int i1 = (int) Math.floor(my - y) + (int) scroll - 4;
            int j1 = i1 / itemHeight;
            return mx >= c - half && mx <= c + half && j1 >= 0 && i1 >= 0 && j1 < entries.size() ? entries.get(j1) : null;
        }

        /** Brings the selected row into view (the game centres it when a screen opens with a selection). */
        void centerOn(E e) {
            int i = entries.indexOf(e);
            if (i >= 0) {
                setScroll(i * itemHeight + itemHeight / 2.0 - (h - 4) / 2.0);
            }
        }

        @Override
        void render(NavGui g, int mx, int my) {
            E hov = over(mx, my) ? at(mx, my) : null;
            if (!g.glowing()) g.blitTex("textures/gui/menu_list_background.png", x, y, right(), bottom() + (int) scroll, w, h, 32, 32, 0xFFFFFFFF);
            g.scissor(x, y, right(), bottom());
            int left = rowLeft(), width = rowWidth, height = itemHeight - 4;
            for (int i = 0; i < entries.size(); i++) {
                int top = rowTop(i), bot = top + itemHeight;
                if (bot >= y && top <= bottom()) {
                    E e = entries.get(i);
                    if (selectable && e == selected) {
                        int x0 = x + (w - width) / 2, x1 = x + (w + width) / 2;
                        g.fill(x0, top - 2, x1, top + height + 2, focused ? 0xFFFFFFFF : 0xFF808080);
                        g.fill(x0 + 1, top - 1, x1 - 1, top + height + 1, 0xFF000000);
                    }
                    e.render(g, i, top, left, width, height, mx, my, e == hov);
                }
            }
            g.noScissor();
            if (g.glowing()) {
                Glow.rule(g.light, x, y - 1, w);
                Glow.rule(g.light, x, bottom(), w);
            } else {
                g.blitTex("textures/gui/header_separator.png", x, y - 2, 0, 0, w, 2, 32, 2, 0xFFFFFFFF);
                g.blitTex("textures/gui/footer_separator.png", x, bottom(), 0, 0, w, 2, 32, 2, 0xFFFFFFFF);
            }
            if (maxScroll() > 0) {
                int l = scrollbarX();
                int bar = Math.max(32, Math.min(h - 8, (int) ((float) (h * h) / maxPosition())));
                int k = Math.max(y, (int) scroll * (h - bar) / maxScroll() + y);
                if (g.glowing()) {
                    Glow.scroller(g.light, l, y, h, k, bar);
                } else {
                    g.sprite("widget/scroller_background", l, y, 6, h);
                    g.sprite("widget/scroller", l, k, 6, bar);
                }
            }
        }

        @Override
        boolean scroll(double mx, double my, double dy) {
            if (!over(mx, my)) {
                return false;
            }
            setScroll(scroll - dy * itemHeight / 2.0);
            return true;
        }

        @Override
        boolean click(double mx, double my, int button) {
            if (!over(mx, my)) {
                return false;
            }
            scrolling = button == 0 && maxScroll() > 0 && mx >= scrollbarX() && mx < scrollbarX() + 6;
            if (scrolling) {
                return true;
            }
            E e = at(mx, my);
            if (e == null) {
                return false;
            }
            if (selectable) {
                selected = e;
                focused = true;
            }
            boolean dbl = e == lastClicked && System.currentTimeMillis() - lastClick < 250;
            lastClicked = e;
            lastClick = System.currentTimeMillis();
            // A tab click and its first edit may be in the same input batch.
            if (e instanceof OptionRow) ((OptionRow) e).position(rowTop(entries.indexOf(e)));
            boolean handled = e.click(mx, my, button);
            if (!handled && dbl) {
                doubleClicked(e);
            }
            return true;
        }

        void doubleClicked(E e) {
        }

        @Override
        boolean drag(double mx, double my, int button, double dx, double dy) {
            if (scrolling) {
                double max = Math.max(1, maxScroll());
                int bar = Math.max(32, Math.min(h - 8, (int) ((float) (h * h) / maxPosition())));
                setScroll(scroll + dy * Math.max(1.0, max / (h - bar)));
                return true;
            }
            for (E e : entries) {
                if (e.drag(mx, my, button, dx, dy)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        boolean release(double mx, double my, int button) {
            scrolling = false;
            for (E e : entries) {
                e.release(mx, my, button);
            }
            return false;
        }

        @Override
        boolean key(int key, int mods) {
            if (!selectable || entries.isEmpty() || !focused) {
                return false;
            }
            int i = entries.indexOf(selected);
            if (key == 264 || key == 265) { // down, up
                int n = Math.max(0, Math.min(entries.size() - 1, i + (key == 264 ? 1 : -1)));
                selected = entries.get(n);
                int top = rowTop(n), bot = top + itemHeight;
                if (top < y + 4) {
                    setScroll(scroll - (y + 4 - top));
                } else if (bot > bottom()) {
                    setScroll(scroll + (bot - bottom()));
                }
                return true;
            }
            return false;
        }
    }

    /** A row of the options list: one 310 wide widget or two 150 wide ones, placed at render time like OptionsList. */
    static final class OptionRow extends Entry {
        final List<W> children = new ArrayList<>();
        final int screenW;

        OptionRow(int screenW, W a, W b) {
            this.screenW = screenW;
            children.add(a);
            if (b != null) {
                children.add(b);
            }
        }

        @Override
        void render(NavGui g, int index, int top, int left, int width, int height, int mx, int my, boolean hovered) {
            position(top);
            for (W c : children) c.render(g, mx, my);
        }

        void position(int top) {
            int x = screenW / 2 - 155;
            for (W c : children) {
                c.inRow(x, top);
                x += 160;
            }
        }

        @Override
        boolean click(double mx, double my, int button) {
            for (W c : children) {
                if (c.click(mx, my, button)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        boolean drag(double mx, double my, int button, double dx, double dy) {
            for (W c : children) {
                if (c.drag(mx, my, button, dx, dy)) {
                    return true;
                }
            }
            return false;
        }

        @Override
        boolean release(double mx, double my, int button) {
            for (W c : children) {
                c.release(mx, my, button);
            }
            return false;
        }

        @Override
        void widgets(Consumer<W> out) {
            children.forEach(out);
        }
    }
}
