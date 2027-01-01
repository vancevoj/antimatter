package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.mesher.Builds;
import ee.vance.antimatter.mesher.CubeMesh;
import ee.vance.antimatter.core.Mem;
import ee.vance.antimatter.gl.GL;
import ee.vance.antimatter.gl.Atlas;
import ee.vance.antimatter.gl.Layout;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import net.minecraft.client.renderer.WorldRenderer;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GLContext;

/** Render-thread bridge from a display-list number to the two section buffers. Occlusion boxes stay lists. */
public final class Land {
    private Land() { }

    private static final ArrayList<Store.Piece> DRAW = new ArrayList<Store.Piece>();
    private static final Layout PACKED = new Layout(7, 0, 3, 4, 6, -1, true);
    private static Store.Piece[] pieces = new Store.Piece[0];
    private static final long[] ANY = new long[0];
    private static long[][] sprites = new long[0][];
    private static int first, slot = -1, length;
    private static int[] packed = new int[32768];
    private static ByteBuffer data = BufferUtils.createByteBuffer(packed.length * 4);
    private static WorldRenderer section;
    private static boolean list, supported;
    private static long uploads, fallback;

    public static void reset(int base, WorldRenderer[] sections) {
        int count = sections == null ? 0 : sections.length;
        for (Store.Piece p : pieces) Store.free(p);
        pieces = new Store.Piece[count * 3];
        sprites = new long[pieces.length][];
        supported = count > 0 && SectionHooks.supported();
        SectionGraph.reset(supported ? sections : null);
        Builds.reset(supported ? count : 0);
        first = base;
        slot = -1;
        section = null;
        DRAW.clear();
    }

    public static void discard(int id) {
        int i = id - first;
        if (i >= 0 && i < pieces.length) {
            Store.free(pieces[i]);
            pieces[i] = null;
            sprites[i] = null;
        }
    }

    public static boolean enabled() { return supported && Feature.TERRAIN.on(); }

    public static boolean begin(WorldRenderer renderer, int id) {
        discard(id);
        if (!enabled() || id < first || id - first >= pieces.length
                || !GLContext.getCapabilities().OpenGL15) return false;
        slot = id - first;
        section = renderer;
        length = 0;
        list = false;
        return true;
    }

    public static boolean active() { return slot >= 0; }

    private static ByteBuffer bytes() {
        if (data.capacity() < length * 4) data = BufferUtils.createByteBuffer(packed.length * 4);
        Mem.copy(packed, 0, Mem.address(data), length);
        data.clear();
        data.limit(length * 4);
        return data;
    }

    /** Capture any number of full tessellator buffers, including the automatic flush on overflow.
     * An unfamiliar format goes into a normal list, preserving earlier geometry and draw order. */
    public static boolean capture(int[] raw, int count, int mode, int format) {
        if (!active() || list) return false;
        if (mode != 7 || format != 7 || (count & 3) != 0) {
            list = true;
            fallback++;
            GL.glNewList(first + slot, 4864);
            GL.glPushMatrix();
            GL.glTranslatef(section.posXClip, section.posYClip, section.posZClip);
            GL.glTranslatef(-8, -8, -8);
            GL.glScalef(1.000001f, 1.000001f, 1.000001f);
            GL.glTranslatef(8, 8, 8);
            if (length != 0) GL.draw(7, bytes(), length / 7, PACKED);
            return false;
        }
        int end = length + count * 7;
        if (end > packed.length) packed = Arrays.copyOf(packed, Math.max(end, packed.length * 2));
        for (int i = 0, j = length; j < end; i += 8, j += 7) {
            packed[j] = raw[i];
            packed[j+1] = raw[i+1];
            packed[j+2] = raw[i+2];
            packed[j+3] = raw[i+5];
            packed[j+4] = raw[i+3];
            packed[j+5] = raw[i+4];
            packed[j+6] = raw[i+7];
        }
        length = end;
        return true;
    }

    /** Publish a complete opaque section. Water and tile renderers use the original path. */
    public static void install(WorldRenderer w, int id, CubeMesh mesh) {
        if (!begin(w, id)) throw new IllegalStateException("Terrain changed while building a section");
        int[] previous = packed;
        packed = mesh.data;
        length = mesh.words;
        try {
            finish(0);
            discard(id + 1);
            SectionGraph.install(w.chunkIndex, mesh.links);
        } finally {
            packed = previous;
            slot = -1;
            section = null;
        }
    }

    public static void finish(int pass) {
        if (pass == 0 && !list) Builds.verify(section, packed, length);
        if (list) {
            GL.glPopMatrix();
            GL.glEndList();
        } else if (length != 0) {
            Faces.Sides sides = pass == 0 && Feature.FACES.on() ? Faces.ordered(packed, length, 7) : null;
            pieces[slot] = Store.upload(section.posX, section.posY, section.posZ, bytes(), length / 7, sides);
            if (Feature.ANIMATIONS.on()) sprites[slot] = Atlas.pictures(packed, length / 28, 7, 4);
            uploads++;
        }
        slot = -1;
        section = null;
    }

    /** The order of lists within each group matters for translucent faces and equal depth. */
    public static void draw(IntBuffer ids, int x, int y, int z, double cx, double cy, double cz) {
        GL.glPushMatrix();
        GL.glTranslatef((float)(x - cx), (float)(y - cy), (float)(z - cz));
        double[] eye = EYE;
        GL.eye(eye);
        SectionGraph.view(x + eye[0], y + eye[1], z + eye[2]);
        Store.begin(x + eye[0], y + eye[1], z + eye[2]);
        int start = ids.position();
        if (Atlas.watching()) {
            for (int i = start; i < ids.limit(); i++) {
                int index = ids.get(i) - first;
                Atlas.land(index < 0 || index >= pieces.length || pieces[index] == null ? ANY : sprites[index]);
            }
            Atlas.endLand();
        }
        for (int i = start; i <= ids.limit(); i++) {
            int index = i == ids.limit() ? -1 : ids.get(i) - first;
            Store.Piece p = index >= 0 && index < pieces.length ? pieces[index] : null;
            if (p != null) {
                if (start < i) {
                    IntBuffer group = ids.duplicate();
                    group.position(start);
                    group.limit(i);
                    GL.glCallLists(group);
                }
                if (!SectionGraph.hidden(index)) DRAW.add(p);
                start = i + 1;
            } else if (!DRAW.isEmpty()) {
                Store.drawSections(DRAW, x, y, z, true);
                DRAW.clear();
            }
        }
        if (start < ids.limit()) {
            IntBuffer group = ids.duplicate();
            group.position(start);
            GL.glCallLists(group);
        }
        GL.glPopMatrix();
    }

    private static final double[] EYE = new double[3];
    public static String stats() { return uploads + " section uploads, " + fallback + " ordinary lists"; }
}
