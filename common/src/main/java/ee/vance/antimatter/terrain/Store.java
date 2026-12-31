package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.gl.GL;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * The land in graphics memory. The world is divided into squares of 256 blocks; every square has a few large buffers, and positions are
 * stored relative to the square or the section, according to the game's model matrix. Only used on the game thread, except {@link #drop}.
 */
public final class Store {
    /** log2 of a square's side in blocks. */
    public static final int SQUARE = 8;
    /** Bytes per vertex: position 3 floats, color 4 bytes, texture 2 floats, light 2 shorts. */
    public static final int VERTEX = 28;
    private static final int SMALL = 1 << 16, LARGE = 1 << 19;

    private static final class Square {
        final int x, z;
        final ArrayList<Page> pages = new ArrayList<Page>();
        Square(int x, int z) { this.x = x; this.z = z; }
    }

    private static final class Page {
        final Square square;
        final Arena arena;
        int buffer;
        /** What to draw of it: first vertex and number of vertices, in turn. */
        int[] list = new int[512];
        int n;
        Page(Square s, int size) { square = s; arena = new Arena(size); }
    }

    /** One layer of one section. */
    public static final class Piece {
        private Page page;
        private int first, count, x, y, z;
        private Faces.Sides sides;
    }

    /** The layers of one section, tied to what the game knows about it. */
    public static final class Mesh {
        public final Piece[] layer = new Piece[4];
        /** Sorted sides from the thread that built it, until it is uploaded. */
        public final Faces.Sides[] sides = new Faces.Sides[4];
        /** Moving pictures on its faces, see gl/Atlas. */
        public long[] pictures;
        private boolean gone;
    }

    private static final Map<Long, Square> SQUARES = new HashMap<Long, Square>();
    private static final ConcurrentLinkedQueue<Mesh> DROPPED = new ConcurrentLinkedQueue<Mesh>();
    private static long bytes, used, uploaded;
    private static int pages;
    /** Grows whenever something in the store changes place. */
    public static int version;

    private Store() {
    }

    /** The middle of the square a block lies in, along x or z; along y it is always 128. */
    public static int middle(int block) { return (block >> SQUARE << SQUARE) + (1 << SQUARE - 1); }

    public static final int MIDDLE_Y = 128;

    /** Puts a finished layer into graphics memory. data: from its start, count vertices. x, z: any block of the section. */
    public static Piece upload(int x, int z, ByteBuffer data, int count, Faces.Sides sides) {
        if (count == 0) return null;
        int sx = x >> SQUARE, sz = z >> SQUARE;
        long key = (long) sx << 32 | sz & 0xFFFFFFFFL;
        Square s = SQUARES.get(key);
        if (s == null) SQUARES.put(key, s = new Square(sx, sz));
        Piece p = new Piece();
        p.count = count;
        p.sides = sides;
        p.first = -1;
        for (int i = s.pages.size() - 1; i >= 0 && p.first < 0; i--) {
            p.page = s.pages.get(i);
            if (p.page.arena.free() >= count) p.first = p.page.arena.take(count);
        }
        if (p.first < 0) {
            int size = Math.min(LARGE, SMALL << Math.min(3, s.pages.size()));
            Page n = p.page = new Page(s, Math.max(size, count));
            n.buffer = GL15.glGenBuffers();
            GL.glBindBuffer(34962, n.buffer);
            GL15.glBufferData(34962, (long) n.arena.size * VERTEX, 35044);
            s.pages.add(n);
            pages++;
            bytes += (long) n.arena.size * VERTEX;
            p.first = n.arena.take(count);
        } else {
            GL.glBindBuffer(34962, p.page.buffer);
        }
        data.position(0);
        data.limit(count * VERTEX);
        GL15.glBufferSubData(34962, (long) p.first * VERTEX, data);
        data.limit(data.capacity());
        GL15.glBindBuffer(34962, 0);
        used += (long) count * VERTEX;
        uploaded += (long) count * VERTEX;
        version++;
        return p;
    }

    /** The same buffers with vertices relative to the section origin. */
    public static Piece upload(int x, int y, int z, ByteBuffer data, int count, Faces.Sides sides) {
        Piece p = upload(x, z, data, count, sides);
        if (p != null) {
            p.x = x;
            p.y = y;
            p.z = z;
        }
        return p;
    }

    /** From any thread: nobody draws this one any more. */
    public static void drop(Mesh m) {
        if (m != null) DROPPED.add(m);
    }

    public static void free(Piece p) {
        if (p == null || p.page == null) return;
        Page g = p.page;
        p.page = null;
        g.arena.give(p.first, p.count);
        used -= (long) p.count * VERTEX;
        version++;
        if (!g.arena.empty()) return;
        GL.flush();
        GL15.glDeleteBuffers(g.buffer);
        pages--;
        bytes -= (long) g.arena.size * VERTEX;
        g.square.pages.remove(g);
        if (g.square.pages.isEmpty()) SQUARES.remove((long) g.square.x << 32 | g.square.z & 0xFFFFFFFFL);
    }

    /** Once per frame: room of sections that are gone. */
    public static void clean() {
        for (Mesh m; (m = DROPPED.poll()) != null; ) {
            if (m.gone) continue;
            m.gone = true;
            for (int i = 0; i < 4; i++) {
                free(m.layer[i]);
                m.layer[i] = null;
            }
        }
    }

    /** Bytes sent since the last question. */
    public static long sent() {
        long u = uploaded;
        uploaded = 0;
        return u;
    }

    // ---- drawing

    private static final ArrayList<Page> PENDING = new ArrayList<Page>();
    private static IntBuffer firsts = BufferUtils.createIntBuffer(1 << 14), counts = BufferUtils.createIntBuffer(1 << 14);
    private static double cameraX, cameraY, cameraZ;
    private static long calls, ranges;

    /** Before the pieces of a layer: where the camera is in the world. */
    public static void begin(double x, double y, double z) {
        cameraX = x;
        cameraY = y;
        cameraZ = z;
    }

    /** Adds a piece to what {@link #draw} draws. */
    public static void add(Piece p) {
        Page g = p.page;
        if (g == null) return;
        boolean first = g.n == 0;
        ranges(p, (float) (cameraX - ((g.square.x << SQUARE) + (1 << SQUARE - 1))), (float) (cameraY - MIDDLE_Y),
                (float) (cameraZ - ((g.square.z << SQUARE) + (1 << SQUARE - 1))));
        if (first && g.n != 0) PENDING.add(g);
    }

    private static void ranges(Piece p, float x, float y, float z) {
        Page g = p.page;
        Faces.Sides s = p.sides;
        if (s == null || !Feature.FACES.on()) {
            put(g, p.first, p.count);
            return;
        }
        if (s.spans != null) {
            int from = 0;
            for (int i = 0; i < s.length; i += 2) {
                int k = s.spans[i] & 7, start = s.spans[i] >>> 3;
                float m = k < Faces.ANY ? -.01f : .01f;
                if (Faces.seen(s, k, x + m, y + m, z + m)) continue;
                if (start > from) put(g, p.first + from, start - from);
                from = s.spans[i + 1];
            }
            if (from < p.count) put(g, p.first + from, p.count - from);
            return;
        }
        int at = p.first, from = -1;
        for (int k = 0; k < Faces.SIDES; k++) {
            int c = s.count[k];
            if (c == 0) continue;
            float m = k < Faces.ANY ? -.01f : .01f; // a hair of doubt goes to drawing it
            if (Faces.seen(s, k, x + m, y + m, z + m)) {
                if (from < 0) from = at;
            } else if (from >= 0) {
                put(g, from, at - from);
                from = -1;
            }
            at += c;
        }
        if (from >= 0) put(g, from, at - from);
    }

    private static void put(Page g, int first, int count) {
        int n = g.n;
        int[] l = g.list;
        if (n > 0 && l[n - 2] + l[n - 1] == first) { // follows the one before it
            l[n - 1] += count;
            return;
        }
        if (n == l.length) g.list = l = Arrays.copyOf(l, n * 2);
        l[n] = first;
        l[n + 1] = count;
        g.n = n + 2;
    }

    /** Draws what was added, buffer by buffer. The current matrix is the one of the camera at x, y, z. */
    public static void draw(double x, double y, double z) {
        if (PENDING.isEmpty()) return;
        start();
        for (int i = 0; i < PENDING.size(); i++) page(PENDING.get(i), x, y, z);
        PENDING.clear();
        end();
    }

    /** Blended land: the pieces keep the order they are given in. */
    public static void drawInOrder(List<Piece> pieces, double x, double y, double z) {
        if (pieces.isEmpty()) return;
        start();
        Page g = null;
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            if (p.page == null) continue;
            if (g != null && p.page != g) page(g, x, y, z);
            g = p.page;
            put(g, p.first, p.count);
        }
        if (g != null) page(g, x, y, z);
        end();
    }

    /** Preserve section order and the exact camera transform without a buffer or matrix readback per section. */
    public static void drawSections(List<Piece> pieces, double x, double y, double z) {
        drawSections(pieces, x, y, z, false);
    }

    /** With display lists the base position is the group origin. The current matrix already moves the group. */
    public static void drawSections(List<Piece> pieces, double x, double y, double z, boolean lists) {
        if (pieces.isEmpty()) return;
        start();
        Page bound = null;
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            Page g = p.page;
            if (g == null) continue;
            ranges(p, (float) (cameraX - p.x), (float) (cameraY - p.y), (float) (cameraZ - p.z));
            if (g.n == 0) continue;
            if (bound != g) bind(bound = g);
            if (lists) GL.placeList((float) (p.x - x), (float) (p.y - y), (float) (p.z - z));
            else GL.placeSection((float) (p.x - x), (float) (p.y - y), (float) (p.z - z));
            submit(g);
        }
        end();
    }

    private static void start() {
        GL.sync();
        GL11.glEnableClientState(32884);
        GL11.glEnableClientState(32886);
        GL11.glEnableClientState(32888);
        GL13.glClientActiveTexture(33985);
        GL11.glEnableClientState(32888);
        GL13.glClientActiveTexture(33984);
    }

    private static void page(Page g, double x, double y, double z) {
        Square s = g.square;
        GL.place((float) ((s.x << SQUARE) + (1 << SQUARE - 1) - x), (float) (MIDDLE_Y - y), (float) ((s.z << SQUARE) + (1 << SQUARE - 1) - z), 1.0000002f);
        bind(g);
        submit(g);
    }

    private static void bind(Page g) {
        GL15.glBindBuffer(34962, g.buffer);
        GL11.glVertexPointer(3, 5126, VERTEX, 0L);
        GL11.glColorPointer(4, 5121, VERTEX, 12L);
        GL11.glTexCoordPointer(2, 5126, VERTEX, 16L);
        GL13.glClientActiveTexture(33985);
        GL11.glTexCoordPointer(2, 5122, VERTEX, 24L);
        GL13.glClientActiveTexture(33984);
    }

    private static void submit(Page g) {
        int n = g.n / 2;
        if (n > firsts.capacity()) {
            firsts = BufferUtils.createIntBuffer(n * 2);
            counts = BufferUtils.createIntBuffer(n * 2);
        }
        firsts.clear();
        counts.clear();
        int[] l = g.list;
        for (int i = 0; i < n; i++) {
            firsts.put(i, l[i * 2]);
            counts.put(i, l[i * 2 + 1]);
        }
        firsts.limit(n);
        counts.limit(n);
        if (n == 1) GL11.glDrawArrays(7, l[0], l[1]);
        else GL14.glMultiDrawArrays(7, firsts, counts);
        calls++;
        ranges += n;
        g.n = 0;
    }

    private static void end() {
        GL13.glClientActiveTexture(33985);
        GL11.glDisableClientState(32888);
        GL13.glClientActiveTexture(33984);
        GL11.glDisableClientState(32888);
        GL11.glDisableClientState(32886);
        GL11.glDisableClientState(32884);
        GL15.glBindBuffer(34962, 0);
        GL.drawn();
    }

    public static String stats() { return pages + " buffers, " + (bytes >> 20) + " MB, " + (used >> 20) + " MB used, calls " + calls + ", ranges " + ranges; }
}
