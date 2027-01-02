package rip.antimatter.early;

import rip.antimatter.core.Feature;
import rip.antimatter.memory.MemoryFull;
import java.lang.management.*;
import java.util.List;
import net.minecraft.client.Minecraft;
import static rip.antimatter.early.VanillaTitle.message;

/** Do not allocate or run a collector just to estimate memory pressure. */
public final class MemoryNotice {
    private static final MemoryFull pressure = new MemoryFull();
    private static List<GarbageCollectorMXBean> collectors;
    private static long check, pauses, millis, until;
    private static boolean warned;
    private static Surface pen;
    private static String words;

    private MemoryNotice() {}
    public static void poll() {
        if (!Feature.MEM_PROBE.on() || warned) return;
        long now = System.nanoTime();
        if (now < check) return;
        check = now + 500_000_000L;
        boolean first = collectors == null;
        if (first) collectors = ManagementFactory.getGarbageCollectorMXBeans();
        long n = 0, time = 0;
        for (GarbageCollectorMXBean bean : collectors) {
            n += Math.max(0, bean.getCollectionCount());
            time += Math.max(0, bean.getCollectionTime());
        }
        long elapsed = time - millis, count = n - pauses;
        pauses = n;
        millis = time;
        if (first || count <= 0 || elapsed < 150 * count) return;
        Runtime r = Runtime.getRuntime();
        long max = r.maxMemory();
        if (pressure.pause(now, elapsed / count, r.totalMemory() - r.freeMemory(), max)) warn(max, HardwareDefaults.totalRam());
    }

    static void warn(long max, long ram) {
        int gb = (int) Math.round(max / 1073741824.), better = MemoryFull.better(max, ram);
        words = better > 0 ? message("antimatter.memory.text", gb, better) : message("antimatter.memory.noRoom", gb);
        warned = true;
        until = System.nanoTime() + 12_000_000_000L;
    }

    public static void draw() {
        if (!warned || until == 0 || System.nanoTime() >= until) return;
        Minecraft game = Minecraft.getMinecraft();
        if (pen == null) pen = new Surface();
        pen.begin(game);
        try {
            int w = Math.min(240, pen.guiWidth() - 14), x = pen.guiWidth() - w - 7;
            List<String> lines = game.fontRendererObj.listFormattedStringToWidth(words, w - 14);
            Glow.panel(pen, x, 6, w, 24 + 10 * lines.size());
            pen.text(message("antimatter.memory.title"), x + 7, 12, 1, 0xffffcc77);
            int y = 25;
            for (String line : lines) { pen.text(line, x + 7, y, 1, 0xfff7f9ff); y += 10; }
        } finally { pen.end(); }
    }
}
