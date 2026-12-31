package ee.vance.antimatter.modern;

/** How long the thread that draws has waited for the graphics card or the screen, in nanoseconds since the start. */
public final class Waits {
    public static volatile long ns;

    private Waits() {
    }

    @SuppressWarnings("NonAtomicOperationOnVolatileField") // one thread adds
    public static void add(long since) {
        ns += System.nanoTime() - since;
    }
}
