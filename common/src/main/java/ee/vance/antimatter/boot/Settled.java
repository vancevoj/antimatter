package ee.vance.antimatter.boot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;

import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/**
 * Work that is done ahead (classes, creative tabs) belongs to the title screen or behind the first seconds of a world. In
 * those every core builds the land around the player, and on a laptop the graphics card shares its power with them. So it
 * waits until that land is there, twelve seconds at most, and then goes on in small pieces with a pause behind each. A
 * player who opens a screen before has it done at once.
 */
public final class Settled {
    /** In ticks: so long nothing was left to build, and the longest wait. */
    static final int QUIET = 10, LATEST = 240;
    private static final long PIECE = 1_000_000L;

    private static Object world;
    private static int ticks, quiet;
    private static boolean there;
    private static volatile boolean now = true, hurry = true;

    private Settled() {
    }

    /** Every client tick. */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        var screen = mc.gui.screen();
        boolean loading = screen instanceof LevelLoadingScreen, wait = mc.level != null && !(there && mc.level == world);
        step(mc.level, loading, screen != null, wait && mc.levelRenderer.hasRenderedAllSections() && mc.levelExtractor.countRenderedSections() > 10);
    }

    static void step(Object level, boolean loading, boolean screen, boolean built) {
        if (level != world) {
            world = level;
            ticks = quiet = 0;
            there = false;
        }
        if (level == null) {
            now = hurry = !loading;
            return;
        }
        boolean opened = screen && !loading;
        if (!there) {
            ticks++;
            quiet = built ? quiet + 1 : 0;
            there = quiet >= QUIET || ticks >= LATEST;
        }
        now = there || opened;
        hurry = opened;
    }

    /** Whether work done ahead may begin. */
    public static boolean now() {
        return now;
    }

    /**
     * Between two pieces of such work, on its own thread: waits while the world is being built, and pauses for as long as was
     * worked. {@code since}: when the work went on, the answer is the same for the next time. {@code urgent}: somebody waits for it.
     */
    public static long pause(long since, BooleanSupplier urgent) {
        while (!now && !urgent.getAsBoolean()) LockSupport.parkNanos(10_000_000L);
        long worked = System.nanoTime() - since;
        if (worked < PIECE || hurry || urgent.getAsBoolean()) return worked < PIECE ? since : System.nanoTime();
        LockSupport.parkNanos(Math.min(worked, 20 * PIECE));
        return System.nanoTime();
    }
}
