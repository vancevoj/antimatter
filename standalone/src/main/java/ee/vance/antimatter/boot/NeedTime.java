package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Need-time for the background part of the first load: what the player is using now comes first.
 *
 * <p>The background part's applies run on the render thread with a frame budget, but a single apply step cannot be cut
 * (Sophisticated Backpacks rebuilds its shapes in one, 0.8 s on the 174-mod pack and 3.2 s on a 278-mod pack;
 * EntityRenderDispatcher builds every entity renderer in one). Each step is timed; one that took longer than a frame
 * budget is remembered ({@code .antimatter/needtime.txt}), and on the next launch it waits while the player uses the
 * menus. It runs when something needs the background part (a join, a screen), after a second without input, or 15 s
 * after the title. Order is untouched: the next listener's apply only arrives after this one, and a join waits for all.
 *
 * <p>Tried and removed (it did not earn its place): preparing what a world needs first and mod
 * listeners only in free threads, with the background workers niced below the render thread. On the pack the
 * background part ends with the serial model chain either way, and the nice slowed that chain under load.
 */
public final class NeedTime {
    /** Mod listeners whose apply (game thread) took longer than a frame budget last time, with the time in ms. */
    private static final Map<String, Long> HEAVY = new ConcurrentHashMap<>();

    private NeedTime() {
    }

    public static boolean on() {
        return Feature.BOOT_NEED_TIME.on();
    }

    // ---------------------------------------------------------------- learning

    private static Path file() {
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("needtime.txt");
    }

    // ---------------------------------------------------------------- heavy applies

    private static volatile int held;
    private static volatile String heldWhy = "";

    /** Mouse buttons and keys on the menus (screen events). */
    static void input() {
    }

    private static final Map<String, Long> EARLY = new ConcurrentHashMap<>();

    public static List<String> report() {
        if (!on()) {
            return List.of("Need-time order: off");
        }
        return Collections.singletonList(String.format("Need-time: %d heavy background applies known (%s), held %d frames, last ran because: %s",
                HEAVY.size(), String.join(", ", HEAVY.keySet().stream().map(k -> k.substring(k.lastIndexOf('.') + 1) + " " + HEAVY.get(k) + " ms").toList()),
                held, heldWhy.isEmpty() ? "-" : heldWhy)
                + (EARLY.isEmpty() ? "; nothing asked for it early" : "; asked for early: " + new java.util.TreeMap<>(EARLY)));
    }
}
