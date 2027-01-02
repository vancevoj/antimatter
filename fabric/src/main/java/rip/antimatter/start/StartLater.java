package rip.antimatter.start;

/** The window of the start opens at the game's own main method instead of before it. Names no class of the game and none that does: it is asked while those must not be loaded yet. */
public final class StartLater {
    private static Runnable open;

    private StartLater() {
    }

    public static void set(Runnable window) {
        open = window;
    }

    /** At the beginning of the game's main method. */
    public static void run() {
        Runnable window = open;
        open = null;
        if (window != null) window.run();
    }
}
