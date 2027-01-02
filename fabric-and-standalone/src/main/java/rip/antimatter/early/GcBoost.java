package rip.antimatter.early;

import java.util.regex.Pattern;

/**
 * The game on a garbage collector that does not stop it ({@code boot.gc}).
 *
 * <p>Java 21 starts Minecraft on G1, which stops every thread for each collection: on a computer with 4 threads and a
 * 2.5 GB heap that was 65 to 87 pauses a minute of 12 to 15 ms (up to 65 ms) in flight, because G1 keeps the heap small
 * and
 * marks the old generation every few seconds. Generational ZGC collects while the game runs: no
 * pause over 1 ms in the same flight. JVM flags are the only way to choose the collector and players never set them,
 * so the jar's earliest code (FML's graphics bootstrap, about a second in) replaces the process with the very same
 * command plus {@code -XX:+UseZGC} ({@code -XX:+ZGenerational} on JDK 21 and 22, where it is not yet the default):
 * {@code execv} in place, so the process id, the environment, stdin, stdout and stderr and the launcher's hold on the
 * process stay exactly as they were.
 *
 * <p>Only where it is known to be safe: Linux and macOS (no {@code execv} on Windows, which stays on G1), the client
 * launched through NeoForge's bootstrap launcher, JDK 21 or newer, a heap of at least 2 GB that leaves the computer
 * enough of its memory, no JVM options from the environment, and no collector chosen by the player. A bare {@code
 * -XX:+UseG1GC} is what launchers pass by default
 * (GDLauncher, the official launcher, CurseForge), so it is replaced (its G1 tuning flags stay, ZGC ignores them); any
 * other collector switch (Shenandoah, Parallel, Serial, ZGC itself, a ZGC mode) is kept. The exact new JVM flags are
 * tried with {@code java -version} first; any warning or error keeps the launch as it is. A marker property stops a
 * second relaunch. Off with {@code boot.gc=false} in the config, {@code -Dantimatter.gc=keep} or
 * {@code -Dantimatter.safe=true}. {@code boot.gc=auto}: only on up to 4 hardware threads, or where the last G1 session
 * stopped the game 20 times a minute or more for 8 ms or longer, or 1% of the time ({@link GcHistory}).
 */
public final class GcBoost {
    /**
     * On by default on 4 hardware threads or fewer (G1 stops the game there 70 to 90 times a minute for up to 30 ms
     * while it explores, generational ZGC never over 1 ms); elsewhere off, with {@code boot.gc=auto} to decide from
     * this machine's own G1 history.
     */
    public static final boolean DEFAULT_ON = Runtime.getRuntime().availableProcessors() <= 4;
    private static final Pattern GC_FLAG = Pattern.compile("-XX:[+-](Use\\w*GC|ZGenerational)\\b.*");
    private static volatile String status = "";

    private GcBoost() {
    }

    /** One line for /antimatter boot. */
    public static String status() {
        return "GC: " + (status.isEmpty() ? "not checked" : status);
    }
}
