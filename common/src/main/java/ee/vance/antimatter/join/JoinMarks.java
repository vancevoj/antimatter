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

    public static boolean awaitingRespawnPacket() {
        return awaitRespawnPacket;
    }

    public static boolean on() {
        return Feature.BOOT_PROBE.on();
    }

    public static void mark(String name) {
        if (on()) {
            BootClock.world(name);
        }
    }

    public static void beginLevel(String kind) {
        if (!on()) {
            return;
        }
        BootClock.worldBegin(kind);
        levelActive = true;
    }

    /** Server side start of a respawn or dimension change (the client follows with a respawn packet). */
    public static void serverBegin(String kind) {
        if (!on() || awaitRespawnPacket) {
            return;
        }
        beginLevel(kind);
        awaitRespawnPacket = true;
    }

    /** Server: a chunk packet goes out. */
    public static void serverChunkSent(long pos, boolean playerChunk) {
        if (!on()) {
            return;
        }
        if (!levelActive) {
            return;
        }
        mark("server.firstChunkSent");
        if (playerChunk) {
            mark("server.playerChunkSent");
        }
    }
}
