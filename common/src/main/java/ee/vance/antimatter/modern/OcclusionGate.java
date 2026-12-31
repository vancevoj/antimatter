package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.DeviceType;
import ee.vance.antimatter.core.Log;

import java.util.Arrays;
import java.util.Locale;
import java.util.OptionalLong;

/**
 * Whether the look at the depth (Occlusion) pays on this graphics card in this view. While the view moves, short
 * stretches with and without it follow each other now and then, and time marks on the graphics card tell what land costs
 * in both. A resting view needs no decision: there the answer is kept and costs nothing.
 */
final class OcclusionGate {
    /** Frames after a change that do not count, frames that count, and the order of the stretches: a view that slowly changes weighs on both the same. */
    private static final int SKIP = 3, TAKE = 6;
    private static final boolean[] ORDER = {false, true, true, false, false, true, true, false};
    private static final int SLOTS = 4, MARKS = 4;
    /** Shares of a frame. Switching on needs a clear gain, switching off a clear loss, and both a second measurement that says the same. */
    private static final double GAIN = 0.004, LOSS = -0.004;
    private static final long FIRST = 1_000_000_000L, SOON = 2_000_000_000L, LATE = 30_000_000_000L;
    /** A measurement takes at most this part of the time, also where frames are long. */
    private static final int REST = 20;

    private static boolean on, known, doubt;
    private static long due, gap = SOON, last, began;
    private static int moving, scene;

    // ---- a measurement
    private static int window = -1, at;
    private static int kind;
    private static final float[][] land = new float[2][ORDER.length * TAKE], wait = new float[2][ORDER.length * TAKE], took = new float[2][ORDER.length * TAKE], work = new float[2][ORDER.length * TAKE];
    private static final int[] lands = new int[2], frames = new int[2];
    private static GpuQueryPool pool;
    private static final int[] slotKind = new int[SLOTS], marked = new int[SLOTS];
    private static int slot;
    /** This frame's marks are not written yet. A frame that never asked (a short list, a shader pack) writes none: its slot belongs to one before that the card may still work on. */
    private static boolean open;
    private static long waitedBefore, workNow;

    private static long trials, switches;
    private static String result = "not measured yet";

    private OcclusionGate() {
    }

    /** Nothing to measure from here on. */
    static void stop() {
        window = -1;
        moving = 0;
        open = false;
    }

    /** Once in every frame. Whether to look at the depth while the view moves. */
    static boolean frame(boolean busy, int commands) {
        long now = System.nanoTime();
        if (!known) {
            known = true;
            on = RenderSystem.getDevice().getDeviceInfo().type() == DeviceType.DISCRETE;
            due = now + FIRST;
        }
        if (window >= 0) return measure(busy, now, commands);
        if (!busy) {
            moving = 0;
            return on;
        }
        // A much longer or shorter list is another view: the old answer says little about it.
        if (scene > 0 && (commands > scene * 2 || commands * 2 < scene) && due - now > FIRST) {
            due = now + FIRST;
            gap = SOON;
        }
        if (++moving < 30 || now < due) return on;
        window = at = 0;
        kind = 0;
        lands[0] = lands[1] = frames[0] = frames[1] = 0;
        Arrays.fill(slotKind, 0);
        Arrays.fill(marked, 0);
        last = began = now;
        return ORDER[0];
    }

    private static boolean measure(boolean busy, long now, int commands) {
        // What the frame before cost.
        long waited = Waits.ns;
        boolean gap = now - last > 300_000_000L;
        if (kind != 0) {
            int k = kind - 1, i = frames[k]++;
            took[k][i] = (now - last) / 1e6F;
            wait[k][i] = (waited - waitedBefore) / 1e6F;
            work[k][i] = workNow / 1e6F;
        }
        last = now;
        waitedBefore = waited;
        workNow = 0;
        if (!busy || gap) { // the view came to rest, or land was not drawn for a while: nothing to compare any more
            window = -1;
            moving = 0;
            due = Math.max(due, now + FIRST);
            return on;
        }
        slot = (slot + 1) % SLOTS;
        read(slot);
        if (++at > SKIP + TAKE) {
            at = 1;
            if (++window == ORDER.length) {
                window = -1;
                decide(now, commands);
                return on;
            }
        }
        boolean test = ORDER[window];
        slotKind[slot] = kind = at > SKIP ? test ? 2 : 1 : 0;
        open = kind != 0;
        return test;
    }

    private static void read(int s) {
        if (slotKind[s] != 0 && (marked[s] & 12) == 12) {
            OptionalLong[] t = new OptionalLong[MARKS]; // only marks that were set: OpenGL knows no others
            for (int i = 0; i < MARKS; i++) t[i] = (marked[s] >> i & 1) != 0 ? pool.getValue(s * MARKS + i) : OptionalLong.empty();
            if (t[2].isPresent() && t[3].isPresent()) {
                double unit = RenderSystem.getDevice().getDeviceInfo().timestampPeriod() / 1e6, ms = (t[3].getAsLong() - t[2].getAsLong()) * unit;
                if ((marked[s] & 3) == 3 && t[0].isPresent() && t[1].isPresent()) ms += (t[1].getAsLong() - t[0].getAsLong()) * unit;
                int k = slotKind[s] - 1;
                if (ms >= 0 && ms < 1000) land[k][lands[k]++] = (float) ms;
            }
        }
        slotKind[s] = marked[s] = 0;
    }

    /** Before (0) and after (1) the first step's list is made, outside of any pass. */
    static void list(int mark) {
        if (window < 0 || !open) return;
        if (room()) {
            RenderSystem.getDevice().createCommandEncoder().writeTimestamp(pool, slot * MARKS + mark);
            marked[slot] |= 1 << mark;
        }
    }

    /** Before (2) and after (3) land is drawn. */
    static void land(RenderPass pass, int mark) {
        if (window < 0 || !open) return;
        if (room()) {
            pass.writeTimestamp(pool, slot * MARKS + mark);
            marked[slot] |= 1 << mark;
        }
        if (mark == 3) open = false;
    }

    private static boolean room() {
        if (pool == null) pool = RenderSystem.getDevice().createTimestampQueryPool(SLOTS * MARKS);
        return true;
    }

    static boolean measuring() {
        return window >= 0;
    }

    /** What the look costs this thread. */
    static void work(long ns) {
        workNow += ns;
    }

    private static float middle(float[] a, int n) {
        float[] b = Arrays.copyOf(a, n);
        Arrays.sort(b);
        return n == 0 ? 0 : (b[n / 2] + b[(n - 1) / 2]) / 2;
    }

    private static void decide(long now, int commands) {
        due = now + Math.max(SOON, (now - began) * REST);
        if (lands[0] < 3 * TAKE || lands[1] < 3 * TAKE) return;
        trials++;
        float off = middle(land[0], lands[0]), with = middle(land[1], lands[1]), frame = middle(took[0], frames[0]), idle = middle(wait[0], frames[0]), cost = middle(work[1], frames[1]);
        double saved = off - with, share;
        // This thread waits for the graphics card (or for the screen): what the card saves counts. Otherwise what this thread spends counts.
        boolean card = idle > Math.max(0.03F * frame, cost);
        if (card) share = saved / frame;
        else share = saved > 4 * cost && cost < 0.004 * frame ? GAIN * 2 : -cost / frame;
        boolean want = on ? share > LOSS : share > GAIN;
        result = String.format(Locale.ROOT, "land takes %.3f ms with it and %.3f ms without, this thread %.3f ms more, %s", with, off, cost, card ? "the graphics card is the limit" : "the processor is the limit");
        if (want != on) {
            if (doubt) {
                on = want;
                doubt = false;
                switches++;
                gap = SOON;
                Log.info("Terrain occlusion: " + (on ? "on" : "off") + " while the view moves (" + result + ")");
            } else {
                doubt = true;
                due = now;
            }
        } else {
            doubt = false;
            due = now + Math.max(gap, (now - began) * REST);
            gap = Math.min(gap * 2, on ? LATE : LATE / 3);
        }
        scene = commands;
    }

    static String stats() {
        return String.format(Locale.ROOT, "while the view moves: %s; measured %d times, switched %d times, last: %s", on ? "on" : "off", trials, switches, result);
    }
}
