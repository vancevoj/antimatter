package ee.vance.antimatter.modern;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuTexture;

import java.util.Locale;

/**
 * What was used since the graphics card last had to finish everything: which stretches of memory were copied to or from,
 * and which buffers and pictures passes used. A copy or a clearing that touches none of it needs no stop of its own; the
 * one before the next pass is enough for all.
 *
 * <p>Every question here is asked right before the command it is about. The answer true means: a stop comes first, and
 * the notes begin anew with this command.
 */
public final class Barriers {
    private static final int MOST = 384;
    /** Counts the stops: buffers and pictures keep the number of the stretch in which they were last used. */
    private static int period = 1;
    /** Set inside a pass: commands of our own in it write buffers. */
    public static boolean raw;
    /** Something was done that whoever comes next may have to wait for. */
    private boolean pending;
    /** Everything since the last stop is known: copies between buffers, all listed here, and passes and pictures, all marked. */
    private boolean known = true;
    /** The command being recorded is a known one. */
    private boolean noted;
    private final Object[] buffer = new Object[MOST * 2];
    private final long[] from = new long[MOST * 2], to = new long[MOST * 2];
    private final boolean[] written = new boolean[MOST * 2];
    private int count;

    private static long asked, made;

    /** The game's own way: nothing of ours is left to make. */
    public boolean off(boolean wanted) {
        return !wanted && !pending;
    }

    private boolean clash(GpuBuffer b, long at, long size, boolean write) {
        for (int i = 0; i < count; i++) if (buffer[i] == b && (write || written[i]) && at < to[i] && from[i] < at + size) return true;
        return false;
    }

    /** A copy between buffers. A null source is the game's own upload memory, which only the processor writes. */
    public boolean copy(GpuBuffer source, long sourceAt, long sourceSize, GpuBuffer target, long at, long size) {
        boolean stop = !known || count + 2 > MOST * 2 || used(target) || clash(target, at, size, true) || source != null && clash(source, sourceAt, sourceSize, false);
        if (stop) made();
        note(target, at, size, true);
        if (source != null) note(source, sourceAt, sourceSize, false);
        noted = true;
        return stop;
    }

    private void note(GpuBuffer b, long at, long size, boolean write) {
        buffer[count] = b;
        from[count] = at;
        to[count] = at + size;
        written[count++] = write;
    }

    /** A picture is cleared, written or copied, with nothing but upload memory besides. */
    public boolean picture(GpuTexture a, GpuTexture b) {
        boolean stop = !known || used(a) || b != null && used(b);
        if (stop) made();
        mark(a);
        if (b != null) mark(b);
        noted = true;
        return stop;
    }

    /** A pass begins. What it reads and draws into is marked by whoever binds it (mark). */
    public boolean pass() {
        boolean stop = pending;
        if (stop) made();
        return stop;
    }

    /** The pass ends. */
    public void over(boolean unmarked) {
        noted = !unmarked && !raw;
        raw = false;
    }

    /** Any other command of the game, or the end of the list of commands. */
    public boolean other() {
        boolean stop = pending || !known;
        if (stop) made();
        noted = false;
        return stop;
    }

    /** Commands of our own come next, outside a pass. They look after each other and the next pass, nobody marks what they use. */
    public boolean own() {
        boolean stop = pass();
        known = false;
        return stop;
    }

    /** The game asks for a stop after a command. */
    public void after() {
        asked++;
        pending = true;
        known &= noted;
        noted = false;
    }

    private void made() {
        made++;
        period++;
        pending = false;
        known = true;
        for (int i = 0; i < count; i++) buffer[i] = null;
        count = 0;
    }

    private static boolean used(GpuBuffer b) {
        return ((VulkanGpuBuffer) b).antimatter$used == period;
    }

    private static boolean used(GpuTexture t) {
        return ((VulkanGpuTexture) t).antimatter$used == period;
    }

    public static void mark(GpuBuffer b) {
        ((VulkanGpuBuffer) b).antimatter$used = period;
    }

    public static void mark(GpuTexture t) {
        ((VulkanGpuTexture) t).antimatter$used = period;
    }

    public static String stats() {
        return String.format(Locale.ROOT, "GPU stops: %d of the game's %d made", made, asked);
    }
}
