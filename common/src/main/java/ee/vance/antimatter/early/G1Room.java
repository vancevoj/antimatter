package ee.vance.antimatter.early;

/**
 * Give G1 room to grow inside the running JVM ({@code gc.g1Room}).
 *
 * <p>With the heap the launcher allows (say 2.5 GB), G1 keeps the committed heap near 1 GB because its GC time goal is
 * met there. A modded client's live set is 600 MB and more, so the old generation sits above the marking threshold and
 * a concurrent cycle (with a 15 to 33 ms remark) starts every few seconds, and young collections come every half
 * second: 65 to 87 stops a minute on a computer with 4 threads. {@code MinHeapFreeRatio} is one of the few
 * G1 settings a running JVM accepts ({@code manageable}): asking for 66% free after a collection makes G1 commit
 * about three times the live set (never more than the allowed maximum), so the young generation and the marking
 * headroom grow with it. The price is memory the launcher already allowed the game to use.
 *
 * <p>Only on G1, only when the launch does not set the free ratios itself. Off with {@code gc.g1Room=false} or
 * {@code -Dantimatter.safe=true}.
 */
public final class G1Room {
    public static final String KEY = "gc.g1Room";
    /** Give the collector space to finish marking before the next allocation burst. */
    public static final boolean DEFAULT_ON = false;
    private static volatile String status = "";

    private G1Room() {
    }

    public static String status() {
        return "G1 room: " + (status.isEmpty() ? "not checked" : status);
    }
}
