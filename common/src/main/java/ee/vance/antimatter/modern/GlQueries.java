package ee.vance.antimatter.modern;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.frontend.FrontendCommandEncoder;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.util.Arrays;
import java.util.List;

/**
 * Land behind land where the graphics card can neither run compute shaders nor draw lists of its own (PlainDraws). The
 * same two steps as {@link Occlusion}, with what every card since OpenGL 3.3 has: what was seen lately is drawn first;
 * the rest is put together in cells of 4 by 2 by 4 sections, the boxes of each cell are drawn invisibly against that
 * depth and counted, and the cell's land is drawn only when a pixel of its boxes came through. The card decides that by
 * itself in the same frame, so nothing visible is missing; the answers also come back a frame or two later and tell
 * which land belongs in which step.
 */
public final class GlQueries {
    /** Below this many draws it cannot save what it costs. */
    private static final int FEW = 256;
    private static final int RING = 4, UNIT = 11;
    /** In every frame one of so many parts of what is drawn in the first step is asked about as well. */
    private static final int PARTS = 12;
    /** Frames between two new lists that only sort land into the other step. */
    private static final int PATIENCE = 6;

    /** The second step of one list: its commands by cell; and the cells of the first step, only asked about. */
    static final class Cells {
        int count, all;
        /** Per cell: where its commands begin. */
        int[] start;
        /** Per command: its group in the list and its place there, whose faces it draws and which sides. */
        int[] group, command, slot, sides;
        /** Per cell: its boxes. */
        int[] box, boxes;
        /** Per group: one bit a command, drawn in the second step. */
        long[][] later;
        /** This frame's queries. */
        int[] query;

        boolean later(int g, int i) {
            return (later[g][i >> 6] >>> i & 1) != 0;
        }
    }

    // ---- what was seen, by the section's slot in SectionDraws
    private static int[] seen = new int[8192];

    // ---- this frame
    private static final Matrix4f matrix = new Matrix4f();
    private static double eyeX, eyeY, eyeZ, baseX, baseY, baseZ;
    private static int calm, sinceList, frame, textures;
    private static boolean news, settled, conditional, failed;

    // ---- questions on their way
    private static final Cells[] asked = new Cells[RING];
    private static final int[][] queries = new int[RING][0];
    private static final long[] view = new long[RING];
    private static long views;
    private static int slot;

    private static int program, vao, texture, buffer, atMatrix, atOffset;
    private static long boxBytes;
    private static int boxRoom;

    private GlQueries() {
    }

    /** Whether this frame's land is drawn in two steps. */
    static boolean frame(Vec3 camera, int opaque, int commands) {
        frame++;
        sinceList++;
        if (failed || !Feature.TERRAIN_OCCLUSION.on() || opaque < FEW) return false;
        try {
            if (program == 0) setUp();
            boolean same = View.both().equals(matrix) && camera.x == eyeX && camera.y == eyeY && camera.z == eyeZ;
            if (same) {
                calm++;
            } else {
                calm = 0;
                matrix.set(View.both());
                eyeX = camera.x;
                eyeY = camera.y;
                eyeZ = camera.z;
                views++;
                settled = false;
            }
            int t = Occlusion.pictures();
            if (t != textures) { // holes may open
                textures = t;
                views++;
                settled = false;
            }
            collect();
            boolean pays = OcclusionGate.frame(calm < 16, commands);
            conditional = pays || calm >= 16;
            return conditional || OcclusionGate.measuring();
        } catch (Throwable e) {
            fail(e);
            return false;
        }
    }

    private static void fail(Throwable e) {
        failed = true;
        Guard.fail(Feature.TERRAIN_OCCLUSION, e);
    }

    /** Land has to change its step. */
    static boolean news() {
        return news && sinceList >= PATIENCE;
    }

    /** The picture is the same as when the card said that nothing of the second step can be seen. */
    static boolean settled() {
        if (!settled || calm < 16) return false; // until then what the first step draws is looked through as well
        return true;
    }

    // ---- sorting

    private static int[] keys = new int[0], head = new int[0];
    private static long[] cellKey = new long[1024];
    private static int[] cellAt = new int[1024];

    private static int cell(long key, Cells c) {
        int mask = cellAt.length - 1, h = (int) (key * 0x9E3779B97F4A7C15L >>> 40) & mask;
        while (cellAt[h] >= 0 && cellKey[h] != key) h = h + 1 & mask;
        if (cellAt[h] < 0) {
            cellKey[h] = key;
            cellAt[h] = c.all++;
        }
        return cellAt[h];
    }

    /** Puts the solid commands of a list into the two steps. */
    static Cells sort(ChunkSectionLayer[] layers, List<SectionDraws.Group> groups, int total, long places, int stride, Vec3 camera) {
        sinceList = 0;
        news = settled = false;
        views++;
        baseX = Math.floor(camera.x);
        baseY = Math.floor(camera.y);
        baseZ = Math.floor(camera.z);
        Cells c = new Cells();
        c.later = new long[groups.size()][];
        if (keys.length < total) {
            keys = new int[total * 2];
        }
        while (cellAt.length < total * 2) {
            cellAt = new int[cellAt.length * 2];
            cellKey = new long[cellAt.length];
        }
        Arrays.fill(cellAt, -1);
        int n = 0;
        for (int k = 0; k < groups.size(); k++) {
            SectionDraws.Group g = groups.get(k);
            if (layers[g.layer] == ChunkSectionLayer.TRANSLUCENT) continue;
            long[] bits = c.later[k] = new long[(g.count >> 6) + 1];
            for (int i = 0; i < g.count; i++) {
                int slot = g.who[i * 4], sides = g.who[i * 4 + 1], low = g.who[i * 4 + 2], high = g.who[i * 4 + 3];
                if (slot >= seen.length) seen = Arrays.copyOf(seen, Math.max(slot + 1, seen.length * 2));
                long place = places + (long) g.c[i * 5 + 4] * stride;
                int x = MemoryUtil.memGetInt(place), y = MemoryUtil.memGetInt(place + 4), z = MemoryUtil.memGetInt(place + 8);
                boolean near = inside(camera.x - x, low, high, 0) && inside(camera.y - y, low, high, 8) && inside(camera.z - z, low, high, 16);
                boolean first = near || (seen[slot] & sides) != 0;
                if (!first) {
                    bits[i >> 6] |= 1L << i;
                }
                // Cells of both steps have keys of their own; land around the eye is never asked about.
                long key = ((long) (x >> 6 & 0xFFFFFF) << 32 | (long) (z >> 6 & 0xFFFFFF) << 8 | y >> 5 & 0xFF) << 1 | (first ? 1 : 0);
                keys[n] = near ? -1 : cell(key, c);
                n++;
            }
        }
        arrange(c, groups, layers, n, places, stride);
        return c;
    }

    /** An edge of a box (FaceOrder.low). The outermost number stands for "further out than the numbers go": then there is no edge on that side. */
    private static float low(int box, int shift) {
        int v = box >> shift & 255;
        return v == 0 ? -1024 : v / 8F - 2;
    }

    private static float high(int box, int shift) {
        int v = box >> shift & 255;
        return v == 255 ? 1024 : v / 8F - 2;
    }

    private static boolean inside(double at, int low, int high, int shift) {
        return at > low(low, shift) - 1.5 && at < high(high, shift) + 1.5;
    }

    /** Commands by cell, those of the second step first, and a box for every section in a cell. */
    private static void arrange(Cells c, List<SectionDraws.Group> groups, ChunkSectionLayer[] layers, int n, long places, int stride) {
        int all = c.all, second = 0;
        int[] name = new int[all];
        Arrays.fill(name, -1);
        for (int h = 0; h < cellAt.length; h++) if (cellAt[h] >= 0 && (cellKey[h] & 1) == 0) name[cellAt[h]] = 0;
        for (int i = 0; i < all; i++) if (name[i] == 0) name[i] = second++;
        int rest = second;
        for (int i = 0; i < all; i++) if (name[i] < 0) name[i] = rest++;
        c.count = second;
        c.start = new int[all + 1];
        for (int i = 0; i < n; i++) if (keys[i] >= 0) c.start[name[keys[i]] + 1]++;
        for (int i = 0; i < all; i++) c.start[i + 1] += c.start[i];
        int used = c.start[all];
        c.group = new int[used];
        c.command = new int[used];
        c.slot = new int[used];
        c.sides = new int[used];
        c.box = new int[all];
        c.boxes = new int[all];
        c.query = new int[all];
        int[] next = Arrays.copyOf(c.start, all);
        int at = 0;
        for (int k = 0; k < groups.size(); k++) {
            SectionDraws.Group g = groups.get(k);
            if (layers[g.layer] == ChunkSectionLayer.TRANSLUCENT) continue;
            for (int i = 0; i < g.count; i++) {
                int key = keys[at++];
                if (key < 0) continue;
                int q = next[name[key]]++;
                c.group[q] = k;
                c.command[q] = i;
                c.slot[q] = g.who[i * 4];
                c.sides[q] = g.who[i * 4 + 1];
            }
        }
        // One box a section: runs of faces of the same one follow each other within a group.
        if (used > boxRoom) {
            boxRoom = Math.max(4096, used * 2);
            boxBytes = MemoryUtil.nmemReallocChecked(boxBytes, boxRoom * 32L);
        }
        int boxes = 0;
        for (int i = 0; i < all; i++) {
            c.box[i] = boxes;
            int before = -1;
            for (int q = c.start[i]; q < c.start[i + 1]; q++) {
                SectionDraws.Group g = groups.get(c.group[q]);
                int w = c.command[q], low = g.who[w * 4 + 2], high = g.who[w * 4 + 3];
                long place = places + (long) g.c[w * 5 + 4] * stride;
                float x = (float) (MemoryUtil.memGetInt(place) - baseX), y = (float) (MemoryUtil.memGetInt(place + 4) - baseY), z = (float) (MemoryUtil.memGetInt(place + 8) - baseZ);
                float pad = 0.03F + 0.001F * (Math.abs(x) + Math.abs(y) + Math.abs(z));
                float x0 = x + low(low, 0) - pad, y0 = y + low(low, 8) - pad, z0 = z + low(low, 16) - pad;
                float x1 = x + high(high, 0) + pad, y1 = y + high(high, 8) + pad, z1 = z + high(high, 16) + pad;
                if (c.slot[q] == before) {
                    long p = boxBytes + (boxes - 1) * 32L;
                    x0 = Math.min(x0, MemoryUtil.memGetFloat(p));
                    y0 = Math.min(y0, MemoryUtil.memGetFloat(p + 4));
                    z0 = Math.min(z0, MemoryUtil.memGetFloat(p + 8));
                    x1 = Math.max(x1, MemoryUtil.memGetFloat(p + 16));
                    y1 = Math.max(y1, MemoryUtil.memGetFloat(p + 20));
                    z1 = Math.max(z1, MemoryUtil.memGetFloat(p + 24));
                } else {
                    boxes++;
                }
                before = c.slot[q];
                long p = boxBytes + (boxes - 1) * 32L;
                MemoryUtil.memPutFloat(p, x0);
                MemoryUtil.memPutFloat(p + 4, y0);
                MemoryUtil.memPutFloat(p + 8, z0);
                MemoryUtil.memPutFloat(p + 16, x1);
                MemoryUtil.memPutFloat(p + 20, y1);
                MemoryUtil.memPutFloat(p + 24, z1);
            }
            c.boxes[i] = boxes - c.box[i];
        }
        GL33C.glBindBuffer(GL33C.GL_TEXTURE_BUFFER, buffer);
        GL33C.nglBufferData(GL33C.GL_TEXTURE_BUFFER, Math.max(32, boxes * 32L), boxBytes, GL33C.GL_STREAM_DRAW);
        GL33C.glBindBuffer(GL33C.GL_TEXTURE_BUFFER, 0);
    }

    // ---- asking

    /** After the first step: the boxes of every cell of the second, and of a part of the first, against the depth so far. */
    static void ask(Cells c) {
        Arrays.fill(c.query, 0);
        if (!conditional) return;
        int s = slot = (slot + 1) % RING;
        int part = frame % PARTS, n = c.count;
        for (int i = c.count; i < c.all; i++) if (i % PARTS == part || calm > 8 && calm < 12) n++;
        if (queries[s].length < n) {
            int[] more = new int[Math.max(64, n * 2)];
            if (queries[s].length > 0) GL33C.glDeleteQueries(queries[s]);
            GL33C.glGenQueries(more);
            queries[s] = more;
        }
        GlCommandEncoder encoder = encoder();
        GlStateManager state = encoder.stateManager;
        encoder.lastPipeline = null;
        GlLean.program(-1); // the game binds its own things again
        GL33C.glUseProgram(program);
        GL33C.glBindVertexArray(vao);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            GL33C.glUniformMatrix4fv(atMatrix, false, matrix.get(stack.mallocFloat(16)));
        }
        GL33C.glUniform3f(atOffset, (float) (baseX - eyeX), (float) (baseY - eyeY), (float) (baseZ - eyeZ));
        state._activeTexture(GL33C.GL_TEXTURE0 + UNIT);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_BUFFER, texture);
        state._enableDepthTest();
        state._depthFunc(GL33C.GL_GEQUAL);
        state._depthMask(false);
        state._colorMask(0);
        state._disableCull();
        state._disablePolygonOffset();
        int[] ids = queries[s];
        int used = 0;
        for (int i = 0; i < c.all; i++) {
            if (i >= c.count && i % PARTS != part && !(calm > 8 && calm < 12)) continue;
            int q = c.query[i] = ids[used++];
            GL33C.glBeginQuery(GL33C.GL_ANY_SAMPLES_PASSED, q);
            GL33C.glDrawArrays(GL33C.GL_TRIANGLES, c.box[i] * 36, c.boxes[i] * 36);
            GL33C.glEndQuery(GL33C.GL_ANY_SAMPLES_PASSED);
        }
        GL33C.glBindVertexArray(0);
        asked[s] = used == 0 ? null : c;
        order[s] = used == 0 ? null : c.query.clone();
        view[s] = views;
        if (c.count == 0) settled = true;
    }

    private static final int[][] order = new int[RING][];

    /** What follows is drawn only when a box of this cell came through (-1: always again). */
    static int only(Cells c, int cell) {
        if (open) GL33C.glEndConditionalRender();
        open = false;
        if (c == null || cell < 0 || c.query[cell] == 0) return cell;
        GL33C.glBeginConditionalRender(c.query[cell], GL33C.GL_QUERY_WAIT);
        open = true;
        return cell;
    }

    private static boolean open;

    /** Answers that have arrived, never waited for: they decide about the steps of the next list. */
    private static void collect() {
        for (int k = 1; k <= RING; k++) {
            int s = (slot + k) % RING;
            Cells c = asked[s];
            if (c == null) continue;
            int[] q = order[s];
            int last = 0;
            for (int i = q.length - 1; i >= 0 && last == 0; i--) last = q[i];
            if (GL33C.glGetQueryObjecti(last, GL33C.GL_QUERY_RESULT_AVAILABLE) == 0) continue;
            asked[s] = null;
            boolean none = true;
            for (int i = 0; i < q.length; i++) {
                if (q[i] == 0) continue;
                boolean shows = GL33C.glGetQueryObjecti(q[i], GL33C.GL_QUERY_RESULT) != 0;
                boolean second = i < c.count;
                if (second == shows) { // it belongs in the other step
                    news = true;
                    for (int m = c.start[i]; m < c.start[i + 1]; m++) {
                        if (shows) seen[c.slot[m]] |= c.sides[m];
                        else seen[c.slot[m]] &= ~c.sides[m];
                    }
                }
                if (second && shows) none = false;
            }
            if (none && view[s] == views) settled = true;
        }
    }

    // ---- OpenGL

    private static GlCommandEncoder encoder() {
        return (GlCommandEncoder) ((FrontendCommandEncoder) RenderSystem.getDevice().createCommandEncoder()).backend();
    }

    private static void setUp() {
        String vertex = """
                #version 330 core
                uniform samplerBuffer Boxes;
                uniform mat4 View;
                uniform vec3 Offset;
                const int CORNER[36] = int[36](0, 2, 1, 1, 2, 3, 4, 5, 6, 5, 7, 6, 0, 1, 4, 1, 5, 4, 2, 6, 3, 3, 6, 7, 0, 4, 2, 2, 4, 6, 1, 3, 5, 3, 7, 5);
                void main() {
                    int box = gl_VertexID / 36, c = CORNER[gl_VertexID - box * 36];
                    vec3 low = texelFetch(Boxes, box * 2).xyz, high = texelFetch(Boxes, box * 2 + 1).xyz;
                    gl_Position = View * vec4(vec3((c & 1) != 0 ? high.x : low.x, (c & 2) != 0 ? high.y : low.y, (c & 4) != 0 ? high.z : low.z) + Offset, 1.0);
                }
                """, pixel = "#version 330 core\nvoid main() {\n}\n";
        int p = GL33C.glCreateProgram(), v = shader(GL33C.GL_VERTEX_SHADER, vertex), f = shader(GL33C.GL_FRAGMENT_SHADER, pixel);
        GL33C.glAttachShader(p, v);
        GL33C.glAttachShader(p, f);
        GL33C.glLinkProgram(p);
        GL33C.glDeleteShader(v);
        GL33C.glDeleteShader(f);
        if (GL33C.glGetProgrami(p, GL33C.GL_LINK_STATUS) == 0) throw new IllegalStateException(GL33C.glGetProgramInfoLog(p));
        GL33C.glUseProgram(p);
        GL33C.glUniform1i(GL33C.glGetUniformLocation(p, "Boxes"), UNIT);
        atMatrix = GL33C.glGetUniformLocation(p, "View");
        atOffset = GL33C.glGetUniformLocation(p, "Offset");
        GL33C.glUseProgram(0);
        encoder().lastPipeline = null;
        GlLean.program(-1);
        vao = GL33C.glGenVertexArrays();
        buffer = GL33C.glGenBuffers();
        texture = GL33C.glGenTextures();
        encoder().stateManager._activeTexture(GL33C.GL_TEXTURE0 + UNIT);
        GL33C.glBindBuffer(GL33C.GL_TEXTURE_BUFFER, buffer);
        GL33C.nglBufferData(GL33C.GL_TEXTURE_BUFFER, 32, 0, GL33C.GL_STREAM_DRAW);
        GL33C.glBindTexture(GL33C.GL_TEXTURE_BUFFER, texture);
        GL33C.glTexBuffer(GL33C.GL_TEXTURE_BUFFER, GL33C.GL_RGBA32F, buffer);
        GL33C.glBindBuffer(GL33C.GL_TEXTURE_BUFFER, 0);
        program = p;
        Log.info("Terrain occlusion: land behind land is left out, decided by the graphics card with queries");
    }

    private static int shader(int kind, String text) {
        int s = GL33C.glCreateShader(kind);
        GL33C.glShaderSource(s, text);
        GL33C.glCompileShader(s);
        if (GL33C.glGetShaderi(s, GL33C.GL_COMPILE_STATUS) == 0) throw new IllegalStateException(GL33C.glGetShaderInfoLog(s));
        return s;
    }
}
