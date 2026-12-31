package ee.vance.antimatter.boot;

/** Startup state shared by the boot features. */
public final class Boot {
    private static volatile boolean deferredPending;

    private Boot() {
    }

    /** True once every resource reload listener of the first load has applied. */
    public static boolean fullyLoaded() {
        return !deferredPending;
    }

    static void setDeferredPending(boolean pending) {
        deferredPending = pending;
    }
}
