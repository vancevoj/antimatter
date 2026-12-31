package ee.vance.antimatter.boot;

/** Client wiring for the boot features. */
public final class BootClient {
    private BootClient() {
    }

    public static void init() {
        // No loading bar along the bottom of the menus while loading goes on behind them: the screens that
        // wait for it (a queued Play or Join, Finishing loading, the world loading screens) say so themselves.
        JoinLine.init();
    }
}
