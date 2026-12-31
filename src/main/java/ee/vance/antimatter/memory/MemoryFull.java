package ee.vance.antimatter.memory;

/**
 * Tells when the game is out of memory and only cleans up any more: whole cleanups one after the other, and hardly anything is free after each. Then a frame comes every half second, and it looks as
 * if a mod had made the game slow. Knows no game, so that a test can play it.
 */
public final class MemoryFull {
    private static final long WINDOW = 20_000_000_000L;
    private static final int OFTEN = 4;
    private final long[] at = new long[OFTEN];
    private int seen;

    /** A pause of the garbage collector is over. {@code after} and {@code max} in bytes. True: say it. */
    public synchronized boolean pause(long now, long millis, long after, long max) {
        if (millis < 150 || after < max / 100 * 93) return false;
        at[seen++ % OFTEN] = now;
        return seen >= OFTEN && now - at[seen % OFTEN] < WINDOW;
    }

    /** How much to allow instead, in GB: a third more, not less than 6, and at least 3 stay for everything else. 0: this computer has no room for more. */
    public static int better(long max, long ram) {
        long gb = 1L << 30;
        int now = (int) Math.round((double) max / gb), most = (int) (ram / gb) - 3, want = Math.max(6, (int) Math.ceil(max * 4 / 3. / gb));
        return Math.min(want, most) > now ? Math.min(want, most) : 0;
    }
}
