package rip.antimatter.hud;

import rip.antimatter.client.GlowUi;
import com.mojang.serialization.Codec;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The small FPS counter or the performance panel, chosen in Video Settings.
 *
 * <p>The number is an exponential average of the frame time (half a second), updated on every presented frame. It changes
 * at most twice a second and only once the average has clearly left what is shown; each changed digit rolls into the new
 * one in about 120 ms. Muted colour, soft shadow, a little smaller than other text where whole screen pixels allow it.
 */
public final class FpsOverlay {
    public enum Mode {
        OFF("off"), FPS("fps"), PERFORMANCE("performance");

        public final String id;

        Mode(String id) {
            this.id = id;
        }

        static Mode of(String id) {
            return switch (id) {
                case "fps", "left", "right" -> FPS;
                case "performance" -> PERFORMANCE;
                default -> OFF;
            };
        }
    }

    /** Averaging time constant of the frame time, one roll, and the shortest time between two changes, ns. */
    private static final double TAU = 0.5e9;
    private static final long ROLL = 120_000_000L, STEP = 500_000_000L;
    private static final int COLOR = 0xD8C8CCD0;
    private static final int CELL = 9, MAX = 99999;
    private static final String[] DIGIT = {"0", "1", "2", "3", "4", "5", "6", "7", "8", "9"};

    private static long lastPresent;
    /** Frames per second (0 until the first interval). */
    private static double meanRate;
    private static int shown = -1, prev = -1;
    private static long rollStart;
    private static PerformanceOverlay panel;

    private FpsOverlay() {
    }

    static boolean right() {
        return Config.hudCorner.equals("right") || Config.hudCorner.equals("bottomRight");
    }

    static boolean bottom() {
        return Config.hudCorner.equals("bottomLeft") || Config.hudCorner.equals("bottomRight");
    }

    /** Whole screen pixels per font pixel, so the text stays sharp at every GUI scale. */
    static float scale(Minecraft mc) {
        int guiScale = Math.max(1, mc.getWindow().getGuiScale());
        int normal = Math.max(1, Math.round(guiScale * 0.75F));
        int size = switch (Config.hudSize) {
            case "small" -> Math.max(1, normal - 1);
            case "large" -> normal + 1;
            default -> normal;
        };
        return (float) size / guiScale;
    }

    public static Mode mode() {
        return Mode.of(Config.hudFps);
    }

    public static OptionInstance<Mode> option() {
        return new OptionInstance<>(
                "antimatter.options.fpsOverlay",
                OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.fpsOverlay.tooltip")),
                (caption, value) -> Component.translatable("antimatter.options.fpsOverlay." + value.id),
                new OptionInstance.Enum<>(List.of(Mode.values()), Codec.STRING.xmap(Mode::of, m -> m.id)),
                mode(),
                value -> {
                    if (Config.hudFps.equals("right")) Config.set("hud.corner", Config.hudCorner);
                    Config.hudFps = value.id;
                    panel = null;
                    meanRate = 0;
                    lastPresent = 0;
                    shown = prev = -1;
                    Config.set("hud.fps", value.id);
                });
    }

    private static Mode active() {
        return "off".equals(Config.hudFps) || !Feature.HUD.on() ? Mode.OFF : mode();
    }

    /** Every frame handed to the screen. A few multiplies, no allocation. */
    public static void onFrame(long now) {
        if (active() == Mode.OFF) return;
        long dt = now - lastPresent;
        boolean first = lastPresent == 0;
        lastPresent = now;
        if (first || dt <= 0) return;
        // The mean of the rates and not of the times, each for as long as it lasted: that is frames over time, also when they come unevenly.
        double rate = 1e9 / Math.min(dt, 2_000_000_000L);
        if (meanRate <= 0 || dt > 2_000_000_000L) meanRate = rate;
        else meanRate += (rate - meanRate) * (1 - Math.exp(-dt / TAU));
        track(meanRate, now);
    }

    private static void track(double value, long now) {
        int target = (int) Math.clamp(Math.round(value), 0, MAX);
        if (shown < 0) {
            shown = prev = target;
            rollStart = now - ROLL;
        } else if (now - rollStart >= STEP && target != shown && Math.abs(value - shown) >= Math.max(0.75, value * 0.002)) {
            prev = shown;
            shown = target;
            rollStart = now;
        }
    }

    public static void render(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (rip.antimatter.bench.Bench.running()) {   // nothing else is drawn over what is measured
            GlowUi.benchmark(g);
            return;
        }
        Mode m = active();
        if (m == Mode.OFF) return;
        try {
            Minecraft mc = Minecraft.getInstance();
            if (mc.gui.hud.isHidden() || mc.debugEntries.isOverlayVisible() || m == Mode.PERFORMANCE && mc.gui.screen() != null) {
                panel = null;
                return;
            }
            if (shown < 0) return;
            long now = System.nanoTime();
            if (m == Mode.PERFORMANCE) {
                if (panel == null) panel = new PerformanceOverlay();
                panel.render(g, mc, now, shown);
            } else {
                counter(g, mc, now);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.HUD, t);
        }
    }

    private static void counter(GuiGraphicsExtractor g, Minecraft mc, long now) {
        Font font = mc.font;
        // every digit has the width of the widest one, so a rolling digit never moves sideways
        int cell = 0;
        for (String d : DIGIT) cell = Math.max(cell, font.width(d));
        float t = Math.min(1, (float) (now - rollStart) / ROLL), left = 1 - t, moved = 1 - left * left * left;
        boolean rolling = t < 1 && prev != shown;
        int cells = Math.max(digits(shown), rolling ? digits(prev) : 1);
        String label = " FPS";
        int w = cells * cell + font.width(label);
        float s = scale(mc);
        int px = Math.max(1, mc.getWindow().getGuiScale());
        float x = right() ? g.guiWidth() - 2 - w * s : 2, y = bottom() ? g.guiHeight() - 2 - CELL * s : 2;
        g.pose().pushMatrix();
        try {
            g.pose().translate(Math.round(x * px) / (float) px, Math.round(y * px) / (float) px).scale(s, s);
            int power = 1;
            for (int i = 1; i < cells; i++) power *= 10;
            for (int i = 0, cx = 0; i < cells; i++, cx += cell, power /= 10) {
                String a = digit(prev, power), b = digit(shown, power);
                if (!rolling || a.equals(b)) {
                    g.text(font, b, cx, 0, COLOR, true);
                    continue;
                }
                // cut to the cell while it rolls: up when the number grows
                g.enableScissor(cx, 0, cx + cell + 1, CELL);
                int off = Math.round(CELL * moved), dir = shown > prev ? 1 : -1;
                g.text(font, a, cx, -dir * off, COLOR, true);
                g.text(font, b, cx, dir * (CELL - off), COLOR, true);
                g.disableScissor();
            }
            g.text(font, label, cells * cell, 0, COLOR, true);
        } finally {
            g.pose().popMatrix();
        }
    }

    private static String digit(int value, int power) {
        return value < power && power > 1 ? "" : DIGIT[value / power % 10];
    }

    static int digits(int v) {
        int n = 1;
        while (v >= 10) {
            v /= 10;
            n++;
        }
        return n;
    }
}
