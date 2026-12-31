package ee.vance.antimatter.probe;

/**
 * Shader compile work the driver may do inside an ordinary GL call on the render thread: a new program's first draws
 * (Mesa's llvmpipe compiles there; other drivers build state variants there) or a whole shader pack loading. A long
 * driver call right after it is compile work, not a hung GPU: {@link StallWatch} steps no GPU path aside for it.
 * One volatile write per new program or first draw of a terrain variant.
 */
public final class CompileWindow {
    private static volatile long lastNs = Long.MIN_VALUE / 2;

    private CompileWindow() {
    }

    /** Render thread: shader programs were made, or a program is drawn with for the first time, now. */
    public static void programsMade() {
        lastNs = System.nanoTime();
    }

    /** Programs were made or first drawn at or after {@code nanoTime}. */
    public static boolean since(long nanoTime) {
        return lastNs >= nanoTime;
    }
}
