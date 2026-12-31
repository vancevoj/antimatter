package ee.vance.antimatter.gui;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL32;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;

/**
 * Asynchronous cell readback for the pixel proof: glReadPixels into a pixel buffer object, a fence, and a check one or
 * more frames later when the fence has passed. Never stalls the render thread on the GPU.
 */
final class Readback {
    static final int CAPTURE = 0;
    static final int SAMPLE = 1;
    static final int RECHECK = 2;

    record Request(IconCell cell, int kind, AtlasPage page, int x, int y, int side, int offset, IconCell scratch) {
    }

    private static final class Batch {
        int pbo;
        int capacity;
        int used;
        long fence;
        final ArrayList<Request> requests = new ArrayList<>();
    }

    interface Sink {
        void result(Request r, boolean binaryAlpha, boolean guardEmpty, int opaque, long hash);
    }

    private static final ArrayDeque<Batch> POOL = new ArrayDeque<>();
    private static final ArrayDeque<Batch> IN_FLIGHT = new ArrayDeque<>();
    private static Batch open;

    private Readback() {
    }

    private static final ArrayList<Request> QUEUED = new ArrayList<>();

    /** Queues a readback of one cell (inner square plus guard ring). Issued at frame end by {@link #issue()}. */
    static void request(IconCell cell, int kind, AtlasPage page, int innerX, int innerY, int inner, int guard, IconCell scratch) {
        int side = inner + 2 * guard;
        QUEUED.add(new Request(cell, kind, page, innerX - guard, innerY - guard, side, 0, scratch));
        cell.busy++;
    }

    /**
     * Reads every queued cell into pixel buffers and fences them. Each page framebuffer is bound for drawing while it is
     * read: Mesa llvmpipe skips the wait for a queued render to a texture that an earlier queued draw only sampled
     * (it stops at the first scene that references the texture), and returns stale pixels. With the page bound as the
     * render target it always waits. Other drivers order the PBO read on the GPU as GL requires; binding costs nothing.
     */
    static void issue() {
        if (QUEUED.isEmpty()) {
            return;
        }
        int prevDraw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevRead = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int rowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
        int skipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
        int skipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
        int align = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
        GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
        AtlasPage bound = null;
        try {
            for (Request q : QUEUED) {
                if (q.page().dead) {
                    q.cell().busy--;
                    continue;
                }
                int bytes = q.side() * q.side() * 4;
                if (open == null || open.used + bytes > open.capacity) {
                    seal();
                    open = POOL.isEmpty() ? new Batch() : POOL.pop();
                    int cap = Math.max(1 << 20, bytes);
                    if (open.pbo == 0 || open.capacity < cap) {
                        if (open.pbo == 0) {
                            open.pbo = GL15.glGenBuffers();
                        }
                        GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, open.pbo);
                        GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, cap, GL15.GL_STREAM_READ);
                        open.capacity = cap;
                    }
                    open.used = 0;
                }
                if (bound != q.page()) {
                    bound = q.page();
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, bound.fbo);
                }
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, open.pbo);
                GL11.glReadPixels(q.x(), q.y(), q.side(), q.side(), GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, (long) open.used);
                open.requests.add(new Request(q.cell(), q.kind(), q.page(), q.x(), q.y(), q.side(), open.used, q.scratch()));
                open.used += bytes;
            }
        } finally {
            QUEUED.clear();
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
            GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, prevDraw);
            GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, prevRead);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, rowLength);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, skipPixels);
            GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, skipRows);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, align);
        }
        seal();
    }

    /** Ends the open batch with a fence. Called at frame end. */
    static void seal() {
        if (open != null) {
            if (open.requests.isEmpty()) {
                POOL.push(open);
            } else {
                open.fence = GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
                IN_FLIGHT.add(open);
            }
            open = null;
        }
    }

    static int inFlight() {
        return IN_FLIGHT.size() + QUEUED.size() + (open != null && !open.requests.isEmpty() ? 1 : 0);
    }

    /** Processes every batch whose fence has passed, without waiting. If {@code wait}, blocks. */
    static void poll(Sink sink, int guard, boolean wait) {
        while (!IN_FLIGHT.isEmpty()) {
            Batch b = IN_FLIGHT.peek();
            int st = GL32.glClientWaitSync(b.fence, wait ? GL32.GL_SYNC_FLUSH_COMMANDS_BIT : 0, wait ? 2_000_000_000L : 0L);
            if (st != GL32.GL_ALREADY_SIGNALED && st != GL32.GL_CONDITION_SATISFIED) {
                return;
            }
            IN_FLIGHT.poll();
            GL32.glDeleteSync(b.fence);
            b.fence = 0;
            GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, b.pbo);
            ByteBuffer buf = GL30.glMapBufferRange(GL21.GL_PIXEL_PACK_BUFFER, 0, b.used, GL30.GL_MAP_READ_BIT);
            try {
                if (buf != null) {
                    for (Request r : b.requests) {
                        inspect(buf, r, guard, sink);
                    }
                }
            } finally {
                if (buf != null) {
                    GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
                }
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
                for (Request r : b.requests) {
                    r.cell().busy--;
                }
                b.requests.clear();
                b.used = 0;
                POOL.push(b);
            }
        }
    }

    private static void inspect(ByteBuffer buf, Request r, int guard, Sink sink) {
        int side = r.side();
        int base = r.offset();
        boolean binary = true;
        boolean guardEmpty = true;
        int opaque = 0;
        long h = 0xcbf29ce484222325L;
        for (int row = 0; row < side; row++) {
            boolean rowGuard = row < guard || row >= side - guard;
            int p = base + row * side * 4;
            for (int col = 0; col < side; col++, p += 4) {
                int rgba = buf.getInt(p);
                h = (h ^ rgba) * 0x100000001b3L;
                int a = buf.get(p + 3) & 0xFF;
                if (a == 0) {
                    continue;
                }
                if (rowGuard || col < guard || col >= side - guard) {
                    guardEmpty = false;
                } else if (a == 255) {
                    opaque++;
                } else {
                    binary = false;
                }
            }
        }
        sink.result(r, binary, guardEmpty, opaque, h);
    }

    /** Drops everything (GL context still current). */
    static void clear() {
        for (Request q : QUEUED) {
            q.cell().busy--;
        }
        QUEUED.clear();
        seal();
        for (Batch b : IN_FLIGHT) {
            GL32.glDeleteSync(b.fence);
            for (Request r : b.requests) {
                r.cell().busy--;
            }
            b.requests.clear();
            POOL.push(b);
        }
        IN_FLIGHT.clear();
    }
}
