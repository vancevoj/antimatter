package rip.antimatter.terrain;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

import java.nio.ByteBuffer;
import rip.antimatter.shading.PackVertices;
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
        Arena arena;
        final Set<Piece> live = Collections.newSetFromMap(new IdentityHashMap<Piece,Boolean>());
        long change;
        final int stride;
        int buffer;
        boolean slab;
        /** What to draw of it: first vertex and number of vertices, in turn. */
        int[] list = new int[512];
        int n;
        Page(Square s, int size, int stride) { square = s; arena = new Arena(size); this.stride=stride; }
    }

    /** One layer of one section. */
    public static final class Piece {
        private Page page;
        private int first, count, x, y, z, capacity;
        private boolean bounded;
        private double depth;
        private Faces.Sides sides;
    }

    /** The layers of one section, tied to what the game knows about it. */
    public static final class Mesh {
        public boolean coarse;
        int layers, merged;
        private byte[] translucent;

        /** A bounded snapshot. Compare actual data, including ties and shader attributes. */
        public boolean unchanged(ByteBuffer data, int length) {
            if (!Feature.TERRAIN_RESORT_SKIP.on() || length <= 0 || length > 262144) {
                forget(); return false;
            }
            ByteBuffer view = data.duplicate();
            view.position(0); view.limit(length);
            if (translucent != null && length == translucent.length && view.equals(ByteBuffer.wrap(translucent))) return true;
            if (translucent == null || translucent.length != length) {
                forget();
                if (saved + length > 32*1024*1024) return false;
                saved += length; translucent = new byte[length];
            }
            view.get(translucent);
            return false;
        }
        void forget() {
            if (translucent != null) { saved -= translucent.length; translucent = null; }
        }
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
    static boolean distant(List<Piece>[] layers,double x,double y,double z) {
        for (List<Piece> pieces:layers) for (int i=0;i<pieces.size();i++) {
            Piece p=pieces.get(i);
            double a=p.x+8-x,b=p.y+8-y,c=p.z+8-z;
            if (a*a+b*b+c*c<80*80) return false;
        }
        return true;
    }
    static long usedBytes() { return used; }
    private static int pages, saved;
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
        ByteBuffer extended = PackVertices.expand(data, count);
        ByteBuffer compact = extended != null ? extended : Feature.TERRAIN_COMPACT.on() && GLContext.getCapabilities().OpenGL30
                && data.order()==java.nio.ByteOrder.nativeOrder() ? BlockVertex.compact(data,count) : null;
        int stride = extended != null ? PackVertices.STRIDE : compact == null ? VERTEX : BlockVertex.STRIDE;
        int sx = x >> SQUARE, sz = z >> SQUARE;
        long key = (long) sx << 32 | sz & 0xFFFFFFFFL;
        Square s = SQUARES.get(key);
        if (s == null) SQUARES.put(key, s = new Square(sx, sz));
        Piece p = new Piece();
        p.count = count;
        if (Feature.TERRAIN_EARLY_DEPTH.on()) {
            p.bounded=true;
            for(int a=0;a<count && p.bounded;a++) for (int j=0;j<12;j+=4) {
                float coord=data.getFloat(a*VERTEX+j);
                if (!(coord>=-1 && coord<=17)) { p.bounded=false; break; }
            }
        }
        boolean slab = Feature.FIXED_SLOTS.on() && count<=16384 && count>=128;
        p.capacity = slab ? (count+127)&~127 : count;
        p.sides = sides;
        p.first = -1;
        for (int i = s.pages.size() - 1; i >= 0 && p.first < 0; i--) {
            p.page = s.pages.get(i);
            if (p.page.slab==slab && p.page.stride==stride && p.page.arena.free() >= p.capacity) p.first = p.page.arena.take(p.capacity);
        }
        if (p.first < 0) {
            int same=0;
            for (Page page:s.pages) if (page.stride==stride && page.slab==slab) same++;
            int size = Math.min(LARGE, (SMALL >> 2) << Math.min(5,same));
            Page n = p.page = new Page(s, Math.max(size, p.capacity),stride);
            n.slab=slab;
            n.buffer = GL15.glGenBuffers();
            GL.glBindBuffer(34962, n.buffer);
            GL15.glBufferData(34962, (long) n.arena.size * stride, 35044);
            s.pages.add(n);
            pages++;
            bytes += (long) n.arena.size * stride;
            p.first = n.arena.take(p.capacity);
        } else {
            GL.glBindBuffer(34962, p.page.buffer);
        }
        data.position(0);
        data.limit(count * VERTEX);
        Transfer.send((long)p.first * stride,compact==null ? data : compact,sides!=null);
        data.limit(data.capacity());
        GL15.glBindBuffer(34962, 0);
        p.page.live.add(p);
        p.page.change=System.nanoTime();
        used += (long) count * stride;
        uploaded += (long) count * stride;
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
        g.live.remove(p);
        g.change=System.nanoTime();
        g.arena.give(p.first, p.capacity);
        used -= (long) p.count * g.stride;
        version++;
        if (!g.arena.empty()) return;
        GL.flush();
        GL15.glDeleteBuffers(g.buffer);
        pages--;
        bytes -= (long) g.arena.size * g.stride;
        g.square.pages.remove(g);
        if (g.square.pages.isEmpty()) SQUARES.remove((long) g.square.x << 32 | g.square.z & 0xFFFFFFFFL);
    }

    /** Once per frame: room of sections that are gone. */
    public static void clean() {
        shrink();
        for (Mesh m; (m = DROPPED.poll()) != null; ) {
            if (m.gone) continue;
            m.gone = true;
            m.forget();
            for (int i = 0; i < 4; i++) {
                free(m.layer[i]);
                m.layer[i] = null;
            }
        }
    }

    private static long checked;

    /** At most one quiet, sparsely used page a second. Copy on the GPU, then publish the new addresses. */
    private static void shrink() {
        long now=System.nanoTime();
        if (now-checked<1000000000L || !Feature.TERRAIN_SHRINK.on() || !GLContext.getCapabilities().OpenGL31) return;
        checked=now;
        for (Square square:SQUARES.values()) for (Page page:square.pages) {
            Arena old=page.arena;
            if (now-page.change<3000000000L || old.size<=SMALL/4 || old.free()<=old.size/2) continue;
            int needed=old.size-old.free();
            int target=Math.max(SMALL/4,needed+needed/2);
            Arena next=new Arena(target);
            GL.flush();
            int buffer=GL15.glGenBuffers();
            GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER,page.buffer);
            GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER,buffer);
            GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER,(long)target*page.stride,GL15.GL_STATIC_DRAW);
            for (Piece piece:page.live) {
                int dest=next.take(piece.capacity);
                GL31.glCopyBufferSubData(GL31.GL_COPY_READ_BUFFER,GL31.GL_COPY_WRITE_BUFFER,
                        (long)piece.first*page.stride,(long)dest*page.stride,(long)piece.count*page.stride);
                piece.first=dest;
            }
            GL15.glBindBuffer(GL31.GL_COPY_READ_BUFFER,0);
            GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER,0);
            GL15.glDeleteBuffers(page.buffer);
            bytes-=(long)(old.size-target)*page.stride;
            page.buffer=buffer;
            page.arena=next;
            page.change=now;
            version++;
            return;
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
    private static boolean shadow;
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
        if (s == null || shadow || !Feature.FACES.on()) {
            put(g, p.first, p.count);
            return;
        }
        if (s.spans != null) {
            int from = 0;
            for (int i = 0; i < s.length; i += 2) {
                int k = s.spans[i] & 7, start = s.spans[i] >>> 3;
                if (k==7) {
                    if (!Feature.FACE_BANDS.on() || s.planes[i*2]*x+s.planes[i*2+1]*y+s.planes[i*2+2]*z
                            >=s.planes[i*2+3]-.025f) continue;
                } else {
                    float m = k < Faces.ANY ? -.01f : .01f;
                    if (Faces.seen(s, k, x + m, y + m, z + m)) continue;
                }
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

    public static void cast(List<Piece> pieces, double x, double y, double z) {
        shadow = true;
        try { drawSections(pieces, x, y, z); }
        finally { shadow = false; }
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
        boolean fog = !shadow && Feature.TERRAIN_FOG_CULL.on() && !rip.antimatter.shading.Shaders.active();
        if (!lists && !shadow && (Feature.TERRAIN_INDIRECT.on() || Feature.TERRAIN_UBO.on() || Feature.TERRAIN_DRAWID.on()) && GLContext.getCapabilities().OpenGL43) {
            indirect(pieces,x,y,z,fog);
            end();
            return;
        }
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            Page g = p.page;
            if (g == null) continue;
            if (fog && GL.inFog(p.x + 8 - cameraX, p.y + 8 - cameraY, p.z + 8 - cameraZ)) continue;
            ranges(p, (float) (cameraX - p.x), (float) (cameraY - p.y), (float) (cameraZ - p.z));
            if (g.n == 0) continue;
            if (bound != g) bind(bound = g);
            if (lists) GL.placeList((float) (p.x - x), (float) (p.y - y), (float) (p.z - z));
            else GL.placeSection((float) (p.x - x), (float) (p.y - y), (float) (p.z - z));
            submit(g);
        }
        end();
    }

    private static final List<Piece> near = new ArrayList<>();
    private static final float[] view = new float[16];

    /** Crossing an overlapping interval would change equal-depth ties. Only pass separated neighbors. */
    private static List<Piece> nearer(List<Piece> pieces,double x,double y,double z) {
        GL.model(view);
        double width=19.0*(Math.abs(view[2])+Math.abs(view[6])+Math.abs(view[10]))+.01;
        near.clear();
        for (Piece p:pieces) {
            p.depth=-(view[2]*(p.x+8-x)+view[6]*(p.y+8-y)+view[10]*(p.z+8-z));
            int i=near.size();
            near.add(p);
            if (!p.bounded) continue;
            int limit=Math.max(0,i-32);
            while(i>limit && near.get(i-1).bounded && near.get(i-1).depth>p.depth+width) {
                near.set(i,near.get(i-1));
                i--;
            }
            near.set(i,p);
        }
        return near;
    }

    private static final Commands[] lists = {new Commands(),new Commands(),new Commands(),new Commands()};
    static int layer;
    private static final class Commands {
        int buffer;
        int[] resident;
        IntBuffer words = BufferUtils.createIntBuffer(1024);
        int[] stop = new int[0];
        void add(int first,int count,int section) {
            if (words.remaining()<4) {
                IntBuffer bigger=BufferUtils.createIntBuffer(words.capacity()*2);
                words.flip();
                bigger.put(words);
                words=bigger;
            }
            words.put(count).put(1).put(first).put(section);
        }
        void upload() {
            words.flip();
            if (buffer==0) buffer=GL15.glGenBuffers();
            GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER,buffer);
            if (Feature.DEVICE_TERRAIN.on()) {
                if (resident!=null && words.equals(IntBuffer.wrap(resident))) return;
                if (resident==null || resident.length!=words.remaining()) resident=new int[words.remaining()];
                words.duplicate().get(resident);
            } else resident=null;
            GL15.glBufferData(GL40.GL_DRAW_INDIRECT_BUFFER,words,GL15.GL_STREAM_DRAW);
        }
    }

    /** One command stream per layer. Address runs retain the game's order, including translucent ties. */
    private static void indirect(List<Piece> pieces,double x,double y,double z,boolean fog) {
        if (layer==0 && Feature.TERRAIN_EARLY_DEPTH.on() && !rip.antimatter.shading.Shaders.active())
            pieces=nearer(pieces,x,y,z);
        Commands list=lists[layer];
        list.words.clear();
        if (list.stop.length<pieces.size()) list.stop=new int[pieces.size()*2];
        for(int i=0;i<pieces.size();i++) {
            Piece p=pieces.get(i);
            Page g=p.page;
            if (g!=null && !(fog && GL.inFog(p.x+8-cameraX,p.y+8-cameraY,p.z+8-cameraZ))) {
                ranges(p,(float)(cameraX-p.x),(float)(cameraY-p.y),(float)(cameraZ-p.z));
                for(int k=0;k<g.n;k+=2) list.add(g.list[k],g.list[k+1],i);
                g.n=0;
            }
            list.stop[i]=list.words.position()/4;
        }
        if (list.words.position()==0) return;
        int old=GL11.glGetInteger(GL40.GL_DRAW_INDIRECT_BUFFER_BINDING);
        list.upload();
        Page bound=null;
        boolean pages=PageMatrices.begin(pieces.size());
        if (pages) {
            for (Piece p:pieces) PageMatrices.add((float)(p.x-x),(float)(p.y-y),(float)(p.z-z));
            PageMatrices.upload();
        }
        try {
            int first=0;
            for(int i=0;i<pieces.size();i++) {
                Piece p=pieces.get(i);
                int stop=list.stop[i];
                if (first==stop) continue;
                if (p.page!=bound) bind(bound=p.page);
                if (pages) {
                    while(i+1<pieces.size() && pieces.get(i+1).page==bound) stop=list.stop[++i];
                } else GL.placeSection((float)(p.x-x),(float)(p.y-y),(float)(p.z-z));
                if (pages) calls+=PageMatrices.draw(list.words,first,stop);
                else {
                    GL43.glMultiDrawArraysIndirect(GL11.GL_QUADS,16L*first,stop-first,0);
                    calls++;
                }
                ranges+=stop-first;
                first=stop;
            }
        } finally {
            if (pages) PageMatrices.end();
            GL15.glBindBuffer(GL40.GL_DRAW_INDIRECT_BUFFER,old);
        }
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
        long color = PackVertices.bind(g.stride);
        GL11.glVertexPointer(3, g.stride == BlockVertex.STRIDE ? GL30.GL_HALF_FLOAT : GL11.GL_FLOAT, g.stride, 0L);
        GL11.glColorPointer(4, 5121, g.stride, color);
        GL11.glTexCoordPointer(2, 5126, g.stride, g.stride-12L);
        GL13.glClientActiveTexture(33985);
        GL11.glTexCoordPointer(2, 5122, g.stride, g.stride-4L);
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
        PackVertices.end();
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
