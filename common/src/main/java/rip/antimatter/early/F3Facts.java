package rip.antimatter.early;

import rip.antimatter.core.Feature;
import rip.antimatter.cull.EntityCull;
import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.frame.GpuTimer;
import rip.antimatter.land.Land;
import rip.antimatter.scale.RenderScale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.RenderGlobal;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** A single group in the game's right column. Render thread only. */
public final class F3Facts {
    private static final int MARGIN = 3, GAP = 5;
    private static long next, since, reserved = -1;
    private static int top, width, names;
    private static List<String> lines;
    private static final String[] labels = new String[7], values = new String[7];
    private static int count;
    private static boolean plain;

    private F3Facts() {}

    private static int rate() {
        String debug = Minecraft.getMinecraft().debug;
        int split = debug == null ? -1 : debug.indexOf(' ');
        if (split > 0) try { return Integer.parseInt(debug.substring(0, split)); }
        catch (NumberFormatException ignored) {}
        return 0;
    }

    public static String part(int some, int all, String what) {
        return all <= 0 ? "0 " + what : some + " of " + all + " " + what;
    }

    public interface Chunks {
        String am$chunks();
    }

    private static String chunks(RenderGlobal renderer) {
        return renderer instanceof Chunks ? ((Chunks) renderer).am$chunks() : null;
    }

    private static void add(String name, String value) {
        labels[count] = name + ":";
        values[count++] = value;
    }

    public static List<String> lines() {
        long now = System.nanoTime();
        if (lines != null && now < next) return lines;
        Minecraft mc = Minecraft.getMinecraft();
        next = now + 250_000_000L;
        count = 0;
        add("FPS", rate() + ", 1% low " + FrameTimeline.low());
        String gpu = GpuTimer.supported() ? String.format(Locale.ROOT, "%.2f ms", GpuTimer.gpuTime() / 1e6) : "Unavailable";
        add("Frame", String.format(Locale.ROOT, "CPU %.2f ms, GPU %s", FrameTimeline.cpuTime() / 1e6, gpu));
        String drawn = chunks(mc.renderGlobal);
        if (drawn != null && (Feature.TERRAIN.on() || !drawn.startsWith("0 "))) add("Chunks", drawn);
        if (Feature.ENTITY_CULL.on()) add("Mobs", EntityCull.f3Short());
        add("Preset", Goal.name(Goals.selected()));
        int scale = Feature.RENDER_SCALE.on() ? RenderScale.percent() : 100;
        if (scale != 100 && scale > 0) add("Render Scale", scale + "%");
        if (Feature.DISTANT_LAND.on() && Land.range() > 0) add("Distant Land", Land.range() / 16 + " chunks");

        FontRenderer font = mc.fontRendererObj;
        names = 0;
        int w = font.getStringWidth(VersionLine.OWN) + MARGIN;
        List<String> text = new ArrayList<>(count + 1);
        text.add(VersionLine.OWN);
        for (int i = 0; i < count; i++) {
            names = Math.max(names, font.getStringWidth(labels[i]));
            text.add(labels[i] + " " + values[i]);
        }
        for (int i = 0; i < count; i++) w = Math.max(w, names + GAP + font.getStringWidth(values[i]));
        if (w >= width || now - since > 1_000_000_000L) {
            width = w;
            since = now;
        }
        return lines = Collections.unmodifiableList(text);
    }

    public static void append(List<String> right) {
        Minecraft mc = Minecraft.getMinecraft();
        if (!mc.gameSettings.showDebugInfo || !Feature.PROBE.on()) return;
        // Reserve our rows before the changing block details, leaving all other lines intact.
        int at = right.size();
        List<String> text = lines();
        right.add(at, "");
        top = at + 1;
        right.addAll(top, plain ? text : Collections.nCopies(text.size(), ""));
        reserved = FrameTimeline.frameIndex();
    }

    public static void draw() {
        Minecraft mc = Minecraft.getMinecraft();
        if (!mc.gameSettings.showDebugInfo || !Feature.PROBE.on()) return;
        boolean listed = reserved == FrameTimeline.frameIndex();
        if (plain && listed) return;
        FontRenderer font = mc.fontRendererObj;
        ScaledResolution screen = new ScaledResolution(mc, mc.displayWidth, mc.displayHeight);
        int line = font.FONT_HEIGHT, right = screen.getScaledWidth();
        int y = listed ? 2 + line * top : 33;
        if (!listed) lines();
        int x = right - MARGIN - width;
        try {
            Gui.drawRect(x - 1, y - 1, x + width + 1, y + line - 1, 0x90303030);
            Gui.drawRect(x - 1, y + line - 1, x + width + 1, y + line * (count + 1), 0x90505050);
            Gui.drawRect(right - 1, y - 1, right, y + line * (count + 1), -1);
            font.drawString(VersionLine.OWN, x + MARGIN, y, -1);
            for (int i = 0; i < count; i++) {
                y += line;
                font.drawString(labels[i], x + names - font.getStringWidth(labels[i]), y, 0xffe0e0e0);
                font.drawString(values[i], x + names + GAP, y, -1);
            }
        } catch (RuntimeException unsupported) {
            plain = true;
        }
    }
}
