package rip.antimatter.early;

import com.sun.management.HotSpotDiagnosticMXBean;

import java.lang.management.ManagementFactory;

/**
 * Give G1 room to grow inside the running JVM ({@code gc.g1Room}).
 *
 * <p>With the heap the launcher allows (say 2.5 GB), G1 keeps the committed heap near 1 GB because its GC time goal is
 * met there. A modded client's live set is 600 MB and more, so the old generation sits above the marking threshold and
 * a concurrent cycle (with a 15 to 33 ms remark) starts every few seconds, and young collections come every half
 * second: 65 to 87 stops a minute on the potato bed (docs/NOTES-smooth.md). {@code MinHeapFreeRatio} is one of the few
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
    static final int MIN_FREE = Integer.getInteger("antimatter.gc.g1Room.minFree", 66);
    private static volatile String status = "";

    private G1Room() {
    }

    public static String status() {
        return "G1 room: " + (status.isEmpty() ? "not checked" : status);
    }

    /** As early as the edition can, and once. Never throws. */
    public static synchronized void apply() {
        if (!status.isEmpty()) return;
        try {
            boolean recommended = HardwareDefaults.heapRoom(HardwareDefaults.totalRam(), Runtime.getRuntime().maxMemory());
            if (!Boolean.parseBoolean(rip.antimatter.core.Config.text(KEY, String.valueOf(recommended)))) {
                status = "off by setting";
                return;
            }
            boolean g1 = false;
            for (java.lang.management.GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                g1 |= gc.getName().startsWith("G1");
            }
            if (!g1) {
                status = "not G1";
                return;
            }
            for (String a : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
                if (a.startsWith("-XX:MinHeapFreeRatio") || a.startsWith("-XX:MaxHeapFreeRatio")) {
                    status = "kept, the launch sets " + a;
                    rip.antimatter.core.Log.info("GC: " + status());
                    return;
                }
            }
            HotSpotDiagnosticMXBean hs = ManagementFactory.getPlatformMXBean(HotSpotDiagnosticMXBean.class);
            // The JVM refuses a minimum above the maximum. Respect normal shrinking.
            if (MIN_FREE > Integer.parseInt(hs.getVMOption("MaxHeapFreeRatio").getValue())) {
                hs.setVMOption("MaxHeapFreeRatio", String.valueOf(MIN_FREE));
            }
            hs.setVMOption("MinHeapFreeRatio", String.valueOf(MIN_FREE));
            status = "G1 requests " + MIN_FREE + "% of the heap free after collecting (heap up to " + (Runtime.getRuntime().maxMemory() >> 20) + " MB)";
            rip.antimatter.core.Log.info("GC: " + status());
        } catch (Throwable t) {
            status = "not applied: " + t;
            rip.antimatter.core.Log.info("GC: " + status());
        }
    }
}
