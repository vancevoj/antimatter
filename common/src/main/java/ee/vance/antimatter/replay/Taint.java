package ee.vance.antimatter.replay;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;

/**
 * Sentinels for inputs a block entity renderer can read besides its own block entity. Our mixins on the getters
 * (camera, player, hit result, clocks, GL state, foreign buffers, world reads) call in here, but only while a capture
 * is running on the render thread. Outside a capture the cost is one static boolean test.
 *
 * <p>Bits decide what a capture is worth: anything in {@link #DISQUALIFY} means "this output may change without a
 * trigger we can see", so the block entity stays on the normal path. {@link #HIT} alone is allowed because block
 * entities near the crosshair target are never replayed (keyed on focus).
 */
public final class Taint {
    public static final int CAMERA = 1;
    public static final int ENTITY = 1 << 1;
    public static final int HIT = 1 << 2;
    public static final int HIT_LOCATION = 1 << 3;
    public static final int TIME = 1 << 4;
    public static final int GL = 1 << 5;
    public static final int FOREIGN_BUFFER = 1 << 6;
    public static final int FLUSH = 1 << 7;
    public static final int INPUT = 1 << 8;
    public static final int UNSUPPORTED = 1 << 9;
    public static final int ERROR = 1 << 10;
    /** Output depends on the pose matrix itself (camera-relative position), not only on block entity state. */
    public static final int POSE = 1 << 11;
    /** A read we cannot ask again (wall clock, frame timer, view matrices, entity queries, a renderer's own raytrace). */
    public static final int UNKEYABLE = 1 << 12;
    /** Wall clock or frame timer: changes every frame, so keying on it would re-render every frame. */
    public static final int CLOCK = 1 << 13;
    /** Reads that become part of the cache key instead of disqualifying (phase 3). */
    public static final int KEYABLE = CAMERA | ENTITY | HIT | HIT_LOCATION | TIME | INPUT;
    public static final int DISQUALIFY = ~KEYABLE;

    private static final String[] NAMES = {"camera", "player/entity", "hit", "hit-location", "time", "gl", "foreign-buffer",
            "flush", "input", "unsupported-mode", "error", "pose", "unkeyable", "clock"};

    /** True only inside a capture, on the render thread. Read by every sentinel. */
    public static boolean on;
    static int bits;
    static Thread thread;
    static long own;
    static final LongArrayList READS = new LongArrayList();
    static final LongArrayList LIGHT_READS = new LongArrayList();
    /** Keyable reads of this capture, in first-read order (phase 3). */
    static final java.util.ArrayList<Site.Read> KEY_READS = new java.util.ArrayList<>();
    private static boolean inRead;

    private Taint() {
    }

    static void begin(long ownPos) {
        thread = Thread.currentThread();
        bits = 0;
        own = ownPos;
        READS.clear();
        LIGHT_READS.clear();
        KEY_READS.clear();
        on = true;
    }

    static void end() {
        on = false;
    }

    public static void mark(int bit) {
        if (Thread.currentThread() == thread) {
            bits |= bit;
        }
    }

    /**
     * A keyable read: records the site, who was asked (the local player, the camera entity and the crosshair target
     * by role, so the key follows them), the argument and the value seen.
     */
    public static void read(Site site, Object receiver, Object arg, Object value) {
        if (Thread.currentThread() != thread || inRead) {
            return;
        }
        inRead = true;
        boolean wasOn = on;
        on = false;
        try {
            bits |= site.bit;
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            byte role;
            Object r = receiver;
            if (site.isHit()) {
                if (receiver != mc.hitResult) {
                    bits |= UNKEYABLE; // a renderer's own raytrace, not the crosshair
                    return;
                }
                role = Site.ROLE_HIT;
                r = null;
            } else if (receiver != null && receiver == mc.player) {
                role = Site.ROLE_PLAYER;
                r = null;
            } else if (receiver != null && receiver == mc.getCameraEntity()) {
                role = Site.ROLE_CAMERA_ENTITY;
                r = null;
            } else {
                role = Site.ROLE_SELF;
            }
            Object a = arg instanceof double[] d ? d.clone() : arg;
            for (Site.Read x : KEY_READS) {
                if (x.role == role && x.sameCall(site, r, a)) {
                    return;
                }
            }
            if (KEY_READS.size() >= 64) {
                bits |= UNKEYABLE;
                return;
            }
            KEY_READS.add(new Site.Read(site, role, r, a, Site.snapshot(value)));
        } finally {
            on = wasOn;
            inRead = false;
        }
    }

    /** Block state or block entity read at a position. Reads of our own position are covered by the key. */
    public static void blockRead(BlockPos pos) {
        if (Thread.currentThread() != thread || pos == null) {
            return;
        }
        long p = pos.asLong();
        if (p != own && !READS.contains(p)) {
            READS.add(p);
        }
    }

    /** Light read at a position: becomes part of the per-frame key. */
    public static void lightRead(BlockPos pos) {
        if (Thread.currentThread() != thread || pos == null) {
            return;
        }
        long p = pos.asLong();
        if (p != own && !LIGHT_READS.contains(p)) {
            LIGHT_READS.add(p);
        }
    }

    public static String names(int bits) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < NAMES.length; i++) {
            if ((bits & (1 << i)) != 0) {
                if (!sb.isEmpty()) {
                    sb.append('+');
                }
                sb.append(NAMES[i]);
            }
        }
        return sb.isEmpty() ? "none" : sb.toString();
    }
}
