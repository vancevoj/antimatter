package ee.vance.antimatter.frame;

import ee.vance.antimatter.core.Feature;

/**
 * Pieces of the ground that stay away after a teleport, until the player has moved eight blocks. The game walks from section to
 * section to find what can be seen. A section further away than 60 blocks only counts when everything between it and the eye is on the
 * list already; one that is looked at too early is dropped, and nobody looks at it again before the next full walk. So when
 * sections that were never built before have been built, and none has come for a moment, one full walk is asked for. That may find new
 * ones, then there is another; when it finds none it is over. It runs beside the frame, as the game's own do.
 */
public final class WholeView {
    /** So long none may have come: while the player flies they come all the time, and the game walks every eight blocks anyway. */
    static final long CALM = 300_000_000L;
    private static volatile boolean news;
    private static volatile long last;

    private WholeView() {
    }

    /** A section has been built for the first time. Any thread. */
    public static void built() {
        built(System.nanoTime());
    }

    static void built(long now) {
        last = now;
        news = true;
    }

    /** Render thread, once a frame: whether the full walk is due. */
    public static boolean due() {
        return news && Feature.WHOLE_VIEW.on() && due(System.nanoTime());
    }

    static boolean due(long now) {
        if (!news || now - last < CALM) return false;
        news = false;
        return true;
    }
}
