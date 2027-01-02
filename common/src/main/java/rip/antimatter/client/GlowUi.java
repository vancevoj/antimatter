package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.core.Config;
import rip.antimatter.early.Glow;
import rip.antimatter.early.Tint;
import rip.antimatter.early.GlowSigns;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.RealmsButton;
import net.minecraft.client.gui.components.AbstractCycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.VideoSettingsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

import java.time.Duration;
import java.util.Arrays;

/** Draws the controls of Video Settings in the look of {@link Glow}. What they do, their keys and the narrator stay the game's. Render thread. */
public final class GlowUi {
    /** Our own screens that belong to Video Settings. */
    public interface Room {
    }

    /** Draws itself in this look. */
    public interface Own {
    }

    /** What every control carries for this look. */
    public interface Look {
        Glow.State antimatter$state();

        OptionInstance<?> antimatter$option();

        void antimatter$option(OptionInstance<?> option);

        /** The explanation the control has now. */
        Tooltip antimatter$shown();

        Tooltip antimatter$tip();

        void antimatter$tip(Tooltip tip);
    }

    /** A button with several values. */
    public interface Choice {
        int antimatter$index();

        int antimatter$count();

        Component antimatter$name();
    }

    /** The words of an explanation. */
    public interface Words {
        Component antimatter$words();
    }

    private static final Duration DELAY = Duration.ofMillis(420);

    private GlowUi() {
    }

    static void flush() {
        pen.flush();
    }

    public static boolean on() {
        return on(Minecraft.getInstance().gui.screen());
    }

    public static boolean on(Screen s) {
        if (s == null) return false;
        // the shader add-on's screens open from Video Settings
        return s instanceof VideoSettingsScreen || s instanceof Room || s.getClass().getName().startsWith("rip.antimatter.shaders.gui.") ? Config.themeSettings : Config.themeGame;
    }

    /** The picture of a frame takes rectangles here. */
    public interface Brush {
        /** {@code at}: left, top, right, bottom of each; {@code argb}: its four corners. */
        void antimatter$light(float[] at, int[] argb);
    }

    private static final class Pen implements Glow.Canvas {
        private final Font font = Minecraft.getInstance().font;
        private final float pixel;
        private float[] at = new float[1024];
        private int[] argb = new int[1024];
        private int n;
        GuiGraphicsExtractor g;

        Pen(float pixel) {
            this.pixel = pixel;
        }

        @Override
        public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
            if (n + 4 > at.length) {
                at = Arrays.copyOf(at, n * 2);
                argb = Arrays.copyOf(argb, n * 2);
            }
            at[n] = x0;
            at[n + 1] = y0;
            at[n + 2] = x1;
            at[n + 3] = y1;
            argb[n] = Tint.light(tl);
            argb[n + 1] = Tint.light(tr);
            argb[n + 2] = Tint.light(bl);
            argb[n + 3] = Tint.light(br);
            n += 4;
        }

        /** What was drawn so far lies below what comes now. */
        void flush() {
            if (n > 0) ((Brush) g).antimatter$light(Arrays.copyOf(at, n), Arrays.copyOf(argb, n));
            n = 0;
        }

        @Override
        public void text(String words, float x, float y, float scale, int argb) {
            String s = Say.t(words);
            if (argb >>> 24 == 0) return;
            flush();
            g.pose().pushMatrix();
            g.pose().translate(x, y);
            if (scale != 1) g.pose().scale(scale, scale);
            g.text(font, s, 0, 0, Tint.words(argb), false);
            g.pose().popMatrix();
        }

        @Override
        public int width(String s) {
            return font.width(Say.t(s));
        }

        @Override
        public float pixel() {
            return pixel;
        }
    }

    private static Pen pen;

    static Glow.Canvas pen(GuiGraphicsExtractor g) {
        float pixel = 1f / Minecraft.getInstance().getWindow().getGuiScale();
        if (pen == null || pen.pixel != pixel) pen = new Pen(pixel);
        pen.g = g;
        return pen;
    }

    private static Pen world;

    /** The performance overlay, drawn where the pose of {@code g} says. {@code scale}: of that pose. */
    public static void overlay(GuiGraphicsExtractor g, Glow.Overlay o, float scale) {
        float pixel = 1f / (Minecraft.getInstance().getWindow().getGuiScale() * scale);
        if (world == null || world.pixel != pixel) world = new Pen(pixel);
        world.g = g;
        Glow.overlay(world, o);
        world.flush();
    }

    private static Pen debug;

    /** For what lies over the world at the scale of the pose. */
    static Glow.Canvas over(GuiGraphicsExtractor g) {
        float pixel = 1f / (Minecraft.getInstance().getWindow().getGuiScale() * g.pose().m00());
        if (debug == null || debug.pixel != pixel) debug = new Pen(pixel);
        debug.g = g;
        return debug;
    }

    static void flush(Glow.Canvas c) {
        ((Pen) c).flush();
    }

    /** How far the benchmark is, over its world. */
    public static void benchmark(GuiGraphicsExtractor g) {
        float part = rip.antimatter.bench.Bench.part();
        if (part < 0) return;
        Glow.Canvas c = over(g);
        rip.antimatter.early.GlowBench.progress(c, rip.antimatter.bench.Bench.words(), part, g.guiWidth());
        flush(c);
    }

    static Glow.State state(AbstractWidget w) {
        return ((Look) w).antimatter$state();
    }

    static boolean hot(AbstractWidget w) {
        if (pen != null && pen.g != null) {   // the title screen has no room of ours that says so
            int x = pen.g.mouseX(), y = pen.g.mouseY();
            Glow.pointer(x, y, Minecraft.getInstance().isWindowActive() || x != 0 || y != 0);
        }
        return w.isHovered() || w.isFocused() && Minecraft.getInstance().getLastInputType().isKeyboard();
    }

    /** Behind everything, once per picture. */
    public static void room(GuiGraphicsExtractor g, int w, int h) {
        int mouseX = g.mouseX(), mouseY = g.mouseY();
        Glow.frame(mouseX, mouseY, Minecraft.getInstance().isWindowActive() || mouseX != 0 || mouseY != 0);
        Glow.room(pen(g), w, h);
        pen.flush();
    }

    // ---- the game's controls

    public static String key(OptionInstance<?> o) {
        return o != null && o.caption.getContents() instanceof TranslatableContents t ? t.getKey() : "";
    }

    /** "Name: Value" without its name. The languages of the game write the colon in several ways. */
    private static String value(String all, String name) {
        if (!all.startsWith(name)) return all;
        int i = name.length();
        while (i < all.length() && (Character.isWhitespace(all.charAt(i)) || Character.isSpaceChar(all.charAt(i)) || all.charAt(i) == ':' || all.charAt(i) == '\uff1a')) i++;
        return all.substring(i);
    }

    /** The button is a plate with words on it, nothing else: then it can be drawn as a whole. In our own rooms all of them are. */
    public static boolean whole(AbstractButton b) {
        Class<?> k = b.getClass();
        if (k == Button.Plain.class || k == RealmsButton.class) return true;
        if (b instanceof CycleButton<?> c && k == CycleButton.class) return c.displayState != CycleButton.DisplayState.HIDE && plainCycle(c);
        Screen s = Minecraft.getInstance().gui.screen();
        return s instanceof VideoSettingsScreen || s instanceof Room || s != null && s.getClass().getName().startsWith("rip.antimatter.");
    }

    private static <T> boolean plainCycle(CycleButton<T> c) {
        return c.spriteSupplier.apply(c, c.getValue()) == null;
    }

    public static boolean plate(AbstractButton b, GuiGraphicsExtractor g) {
        if (b instanceof Own || !on()) return false;
        Glow.button(pen(g), state(b), b.getX(), b.getY(), b.getWidth(), b.getHeight(), "", b.active, hot(b));
        pen.flush();
        return true;
    }

    /** The words of a button that the game draws: in our color, if they have none of their own. */
    public static Component words(Component words) {
        return Tint.get() == Tint.WHITE || words.getStyle().getColor() != null || !on() ? words : words.copy().withColor(Tint.words(0xFFFFFF) & 0xFFFFFF);
    }

    public static boolean button(AbstractWidget b, GuiGraphicsExtractor g) {
        if (b instanceof Own || !on()) return false;
        var o = ((Look) b).antimatter$option();
        String key = key(o);
        explain(b, key);
        Glow.Canvas c = pen(g);
        if (b instanceof AbstractCycleButton<?> button) {
            Choice k = (Choice) button;
            String name = k.antimatter$name().getString();
            if (button.getValue() instanceof Boolean yes) {
                Glow.toggle(c, state(b), b.getX(), b.getY(), b.getWidth(), b.getHeight(), name, GlowSigns.of(key), yes, b.active, hot(b), false);
            } else {
                Glow.choice(c, state(b), b.getX(), b.getY(), b.getWidth(), b.getHeight(), name, value(b.getMessage().getString(), name), GlowSigns.of(key),
                        k.antimatter$index(), k.antimatter$count(), b.active, hot(b), false);
            }
        } else {
            String all = b.getMessage().getString();
            int cut = all.indexOf(": ");
            if (cut <= 0) {
                Glow.button(c, state(b), b.getX(), b.getY(), b.getWidth(), b.getHeight(), all, b.active, hot(b));
            } else {   // the add-on's own buttons
                String name = all.substring(0, cut), v = all.substring(cut + 2);
                if (v.equalsIgnoreCase("on") || v.equalsIgnoreCase("off")) Glow.toggle(c, state(b), b.getX(), b.getY(), b.getWidth(), b.getHeight(), name, null, v.equalsIgnoreCase("on"), b.active, hot(b), false);
                else Glow.choice(c, state(b), b.getX(), b.getY(), b.getWidth(), b.getHeight(), name, v, null, 0, 0, b.active, hot(b), false);
            }
        }
        pen.flush();
        return true;
    }

    public static boolean slider(AbstractWidget b, GuiGraphicsExtractor g, double at) {
        if (!on()) return false;
        var o = ((Look) b).antimatter$option();
        String key = key(o), all = b.getMessage().getString(), name = o != null ? o.caption.getString() : all.indexOf(": ") > 0 ? all.substring(0, all.indexOf(": ")) : all;
        // The game's caption is not always what it writes on the slider ("Chunk Fade Time", but "Chunk Fade: 0.75 second(s)"): the written name counts.
        int colon = all.indexOf(": ");
        if (!all.startsWith(name) && colon > 0) name = all.substring(0, colon);
        String value = name.equals(all) ? "" : value(all, name);
        if (key.equals("options.chunkFade") && o.get() instanceof Double seconds && seconds > 0) value = String.format(java.util.Locale.ROOT, "%.2f s", seconds);
        explain(b, key);
        Glow.slider(pen(g), state(b), b.getX(), b.getY(), b.getWidth(), b.getHeight(), name, value, GlowSigns.track(key), (float) at, b.active, hot(b));
        pen.flush();
        return true;
    }

    /** A setting that is the game's own says so first, and has an explanation even where the game gives none. On the first page one plain sentence is enough. */
    private static void explain(AbstractWidget w, String key) {
        if (!key.startsWith("options.")) return;
        Look l = (Look) w;
        Tooltip t = l.antimatter$shown();
        if (t != null && t == l.antimatter$tip()) return;
        String simple = rip.antimatter.early.VideoPages.help(key);
        Tooltip n = Tooltip.create(simple != null ? Component.literal(Say.t(simple)) : vanilla(t == null ? Component.translatableWithFallback("antimatter.vanilla." + key, "") : ((Words) t).antimatter$words()));
        l.antimatter$tip(n);
        w.setTooltip(n);
        w.setTooltipDelay(DELAY);
    }

    static Component vanilla(Component words) {
        var all = Component.empty().append(Component.translatableWithFallback("antimatter.vanilla", "Vanilla Minecraft setting").withColor(0xFFFFFF));
        return words.getString().isEmpty() ? all : all.append("\n").append(Component.empty().withColor(0xAEB4C0).append(words));
    }

    // ---- pictures of the game that are replaced here

    /** Scroll bar and search field. True if it was one of them. */
    public static boolean sprite(GuiGraphicsExtractor g, String path, int x, int y, int w, int h) {
        switch (path) {
            case "widget/scroller_background" -> {
                barY = y;
                barH = h;
            }
            case "widget/scroller" -> Glow.scroller(pen(g), x, barY, barH, y, h);
            case "widget/text_field", "widget/text_field_highlighted" -> Glow.field(pen(g), FIELD, x, y, w, h, path.endsWith("highlighted"));
            default -> {
                return false;
            }
        }
        pen.flush();
        return true;
    }

    private static final Glow.State FIELD = new Glow.State();
    private static int barY, barH;

    public static void panel(GuiGraphicsExtractor g, int x, int y, int w, int h) {
        Glow.panel(pen(g), x - 5, y - 5, w + 10, h + 9);
        pen.flush();
    }

    public static void rule(GuiGraphicsExtractor g, int x, int y, int w) {
        Glow.rule(pen(g), x, y, w);
        pen.flush();
    }
}
