package rip.antimatter.frame;

import rip.antimatter.core.Feature;
import org.lwjgl.opengl.GL32;
import org.lwjgl.opengl.GLContext;
import org.lwjgl.opengl.GLSync;

/** One ordered completion marker covers every ring written during a frame. Reuse is never speculative. */
public final class Retirement {
    private static final int MASK = 7;
    private static final GLSync[] ends = new GLSync[MASK + 1];
    private static long next = 1, done;
    private static boolean used;
    private Retirement() {}

    public static boolean grouped() {
        return Feature.FRAME_SYNC.on() || Feature.SYNC_TRIM.on();
    }

    public static long use() { used = true; return next; }
    public static boolean complete(long serial) { return serial <= done; }

    private static boolean passed(int slot, long nanos) {
        int result = GL32.glClientWaitSync(ends[slot], nanos == 0 ? 0 : GL32.GL_SYNC_FLUSH_COMMANDS_BIT, nanos);
        return result == GL32.GL_ALREADY_SIGNALED || result == GL32.GL_CONDITION_SATISFIED;
    }

    static void limit() {
        if (!Feature.FRAME_FENCE.on() || next <= done + 2) return;
        long end = System.nanoTime() + 33000000L;
        int i = (int) Math.max(floor, done + 1) & MASK;
        if (ends[i] != null) while (!passed(i, 500000) && System.nanoTime() < end) {
            if (Thread.currentThread().isInterrupted()) return;
        }
        retire();
    }

    static void retire() {
        while (done + 1 < next) {
            long oldest = Math.max(floor, done + 1);
            int i = (int) oldest & MASK;
            if (ends[i] != null) {
                if (!passed(i, 0)) break;
                GL32.glDeleteSync(ends[i]);
                ends[i] = null;
            }
            done = oldest;
        }
    }

    public static void afterSwap() {
        if (Feature.FRAME_FENCE.on() && GLContext.getCapabilities().OpenGL32) used = true;
        if (!used && done + 1 == next) return;
        retire();
        if (!used) return;
        int i = (int) next & MASK;
        if (ends[i] != null) {
            // We have an entire queue outstanding. Keep the oldest live range covered by a newer fence.
            GL32.glDeleteSync(ends[i]);
            ends[i] = null;
            for (int j = 0; j <= MASK; j++) {
                if (ends[j] != null) GL32.glDeleteSync(ends[j]);
                ends[j] = null;
            }
            floor = next;
        }
        ends[i] = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        next++;
        used = false;
    }

    private static long floor;

    public static void close() {
        for (int i = 0; i <= MASK; i++) if (ends[i] != null) {
            GL32.glDeleteSync(ends[i]);
            ends[i] = null;
        }
        next = 1;
        floor = done = 0;
        used = false;
    }
}
