package rip.antimatter.client;

import rip.antimatter.core.Feature;
import rip.antimatter.early.Goal;
import rip.antimatter.land.Land;
import rip.antimatter.probe.Probe;
import rip.antimatter.scale.RenderScale;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/** What Antimatter says about itself on F3: names and values, new four times a second. Render thread. */
public final class F3Facts {
    public record Fact(String name, String value) {
    }

    private static List<Fact> kept = List.of();
    private static long at;

    private F3Facts() {
    }

    static String title(String version) {
        return "Antimatter " + version;
    }

    /** {@code chunks}, {@code mobs}: this version's own counters. */
    static List<Fact> all(Supplier<String> chunks, Supplier<String> mobs) {
        long now = System.nanoTime();
        if (!kept.isEmpty() && now - at < 250_000_000L) return kept;
        at = now;
        Minecraft mc = Minecraft.getInstance();
        Probe.Stats s = Probe.stats(600);
        List<Fact> l = new ArrayList<>();
        l.add(new Fact("FPS", String.format(Locale.ROOT, "%.0f, 1%% low %.0f", s.fps(), s.low1())));
        l.add(new Fact("Frame", String.format(Locale.ROOT, "CPU %.2f ms, GPU %.2f ms", s.cpuMs(), s.gpuMs())));
        String drawn = chunks.get();
        if (Feature.TERRAIN.on() || !drawn.startsWith("0 ")) l.add(new Fact("Chunks", drawn)); // not when the game or another mod draws them
        if (Feature.ENTITY_CULL.on()) l.add(new Fact("Mobs", mobs.get()));
        l.add(new Fact("Preset", Goal.name(Goals.chosen(mc)) + (Goals.graphics() && Goals.locks() > 0 ? ", " + Goals.locks() + " locked" : "")));
        int scale = Feature.RENDER_SCALE.on() ? RenderScale.percent(false) : 100;
        if (scale != 100) l.add(new Fact("Render Scale", scale + "%"));
        if (Land.here()) l.add(new Fact("Distant Land", Land.range() / 16 + " chunks"));
        return kept = List.copyOf(l);
    }

    /** "312 of 1157 drawn" */
    public static String part(long some, long all, String what) {
        return all <= 0 ? "0 " + what : some + " of " + all + " " + what;
    }
}
