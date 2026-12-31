package ee.vance.antimatter.join;

import ee.vance.antimatter.core.Feature;

/**
 * The first view after joining, respawning or changing the world. "Loading terrain" waits until the section around the
 * player is built and three tenths faded in, a quarter of a second in which only the loading screen is seen; then every
 * section of the view fades in for three quarters of a second of its own. Terrain of the first view stands there as soon
 * as it is built: the screen closes when the player's section is there, and the view is complete that much sooner.
 * Terrain that comes later, while flying, fades in as in the game.
 */
public final class JoinFirstView {
    private static final long LOADING_NS = 30_000_000_000L, AFTER_NS = 3_000_000_000L;
    /** Written on the render thread, read where sections are finished. */
    private static volatile boolean first;
    private static volatile long until;
    private static boolean loading;

    private JoinFirstView() {
    }

    /** The game begins to wait for a new world. */
    public static void begin() {
        until = System.nanoTime() + LOADING_NS;
        loading = first = true;
    }

    /** The loading screen may close (asked in every frame until it has). */
    public static void ready() {
        if (!loading) return;
        loading = false;
        until = System.nanoTime() + AFTER_NS;
    }

    /** Whether a section that is finished now belongs to the first view. */
    public static boolean now() {
        if (!first || !Feature.JOIN_FIRST_VIEW.on()) return false;
        if (System.nanoTime() - until < 0) return true;
        first = false;
        return false;
    }
}
