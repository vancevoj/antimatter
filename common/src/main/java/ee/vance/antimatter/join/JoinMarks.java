package ee.vance.antimatter.join;

import ee.vance.antimatter.boot.BootClock;
import ee.vance.antimatter.core.Feature;

/**
 * Join probe state shared by the client and the integrated server.
 */
public final class JoinMarks {
    /** A join, respawn or dimension change timeline is running and its level checks are live. */
    static volatile boolean levelActive;
    /** The server started a respawn or dimension change; the client's level checks wait for its respawn packet. */
    static volatile boolean awaitRespawnPacket;

    private JoinMarks() {
    }

    public static boolean on() {
        return Feature.BOOT_PROBE.on();
    }

    public static void beginLevel(String kind) {
        if (!on()) {
            return;
        }
        BootClock.worldBegin(kind);
        levelActive = true;
    }
}
