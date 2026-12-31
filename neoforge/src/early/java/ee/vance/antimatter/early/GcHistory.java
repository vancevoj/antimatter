package ee.vance.antimatter.early;

import com.sun.management.GarbageCollectionNotificationInfo;

import javax.management.NotificationEmitter;
import javax.management.openmbean.CompositeData;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * How much G1 actually stopped this machine's game, remembered for the next launch ({@code boot.gc=auto}).
 *
 * <p>A listener on the collectors' notifications (the JVM's own notification thread, nothing on the game's threads)
 * counts stop-the-world pauses while a world is open. When the world closes or after a few minutes in it, the rate is
 * written to {@code .antimatter/gc-history.txt}. Only G1 sessions are written, so a session already relaunched on ZGC
 * never erases the reason it was relaunched.
 */
public final class GcHistory {
    /** Pauses of at least this long count (a visible hitch at the frame rates of a weak computer). */
    static final long HITCH_MS = 8;
    /** At least this many hitch-sized pauses a minute, or this share of the time paused, and ZGC pays. */
    static final double PAYS_PER_MIN = 20;
    static final double PAYS_SHARE = 0.01;

    private static final AtomicLong PAUSES = new AtomicLong();
    private static final AtomicLong PAUSE_MS = new AtomicLong();
    private static volatile boolean counting;
    private static volatile long worldStartNs;
    private static volatile long worldNs;
    private static boolean installed;
    private static volatile boolean g1;

    private GcHistory() {
    }

    /** From the client once a world is open (and again on every tick while it is: cheap). */
    public static void inWorld(boolean open) {
        if (open && !counting) {
            install();
            counting = true;
            worldStartNs = System.nanoTime();
        } else if (!open && counting) {
            counting = false;
            worldNs += System.nanoTime() - worldStartNs;
        }
    }

    private static synchronized void install() {
        if (installed) {
            return;
        }
        installed = true;
        AtExit.add("GC history", GcHistory::save);
        try {
            for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
                g1 |= gc.getName().startsWith("G1");
                if (gc instanceof NotificationEmitter ne) {
                    ne.addNotificationListener((n, h) -> {
                        if (!counting || !GarbageCollectionNotificationInfo.GARBAGE_COLLECTION_NOTIFICATION.equals(n.getType())) {
                            return;
                        }
                        GarbageCollectionNotificationInfo info = GarbageCollectionNotificationInfo.from((CompositeData) n.getUserData());
                        // G1's concurrent cycle reports its remark and cleanup pauses here; the cycle itself is not a pause
                        if (info.getGcName().contains("Concurrent") && !info.getGcCause().contains("Remark") && !info.getGcCause().contains("Cleanup")) {
                            return;
                        }
                        long ms = info.getGcInfo().getDuration();
                        if (ms >= HITCH_MS) {
                            PAUSES.incrementAndGet();
                        }
                        PAUSE_MS.addAndGet(ms);
                    }, null, null);
                }
            }
        } catch (Throwable ignored) {
            // no history: auto stays on G1
        }
    }

    static Path file() {
        return EarlySettings.gameDir().resolve(".antimatter").resolve("gc-history.txt");
    }

    /** After a few minutes in a world, on leaving it, or at exit: this session's G1 pause rate for the next launch. */
    public static synchronized void save() {
        try {
            long ns = worldNs + (counting ? System.nanoTime() - worldStartNs : 0);
            if (!g1 || ns < 60_000_000_000L) {
                return; // not G1, or under a minute in a world: nothing worth remembering
            }
            double min = ns / 60e9;
            String line = String.format(Locale.ROOT, "g1 %.1f %.4f %d %s", PAUSES.get() / min, PAUSE_MS.get() / (ns / 1e6),
                    Runtime.getRuntime().availableProcessors(), System.getProperty("java.vm.version"));
            Files.createDirectories(file().getParent());
            Files.writeString(file(), line + "\n");
        } catch (Throwable ignored) {
            // next session
        }
    }

    /**
     * The last G1 session's verdict: null when there is none, else whether ZGC pays here and why. Format of the file:
     * {@code g1 <hitch pauses per minute> <share of the time paused> <cores> <jvm version>}.
     */
    static String pays() {
        try {
            Path f = file();
            if (!Files.isRegularFile(f)) {
                return null;
            }
            String[] p = Files.readString(f).trim().split(" ");
            double perMin = Double.parseDouble(p[1]);
            double share = Double.parseDouble(p[2]);
            boolean pays = perMin >= PAYS_PER_MIN || share >= PAYS_SHARE;
            return (pays ? "pays: " : "does not pay: ") + String.format(Locale.ROOT, "G1 stopped the last session %.0f times a minute for %d ms or more, %.1f%% of the time",
                    perMin, HITCH_MS, share * 100);
        } catch (Throwable t) {
            return null;
        }
    }
}
