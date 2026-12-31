package ee.vance.antimatter.terrain;

import com.mojang.blaze3d.shaders.ProgramManager;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Log;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * Occlusion for GL 3.3 and macOS 4.1 (no storage buffers, no indirect draws): the same two phases as
 * {@link Occlusion}, decided by the GPU through occlusion queries and conditional rendering, at region granularity.
 * <ol>
 *   <li>Phase 1: sections with a fresh visible hint draw normally.</li>
 *   <li>The boxes of every other section of a region go into one query (any samples passed) against phase 1's depth.</li>
 *   <li>Those sections draw inside {@code glBeginConditionalRender(query, GL_QUERY_WAIT)}: the GPU skips them when no
 *       box fragment survived; the CPU never waits.</li>
 * </ol>
 * Exact for the same reason as the GL 4.3 path. Coarser: one query per region octant (4x2x4 sections), so an
 * octant's hidden sections are only skipped together. Query results are read back later (never waiting) to refresh the hints; visible hints expire after
 * 30 frames so sections that became hidden are tested again.
 */
final class QueryOcclusion {
    private static final int RING = 3;
    private static final int HINT_FRAMES = 30;
    private static Boolean supported;
    private static int program;
    private static int viewBuf;
    private static final int VIEW_BINDING = 1;
    private static int vao;
    private static int vbo;
    private static long boxes;
    private static int boxCap;
    private static long stamp;
    static long builtFrame = -1;

    /** Groups this frame: one per region octant (4x2x4 sections) with candidates. */
    private static int groups;
    private static int[] groupStart = new int[64];
    private static int[] groupCount = new int[64];
    private static int[] groupFill = new int[64];
    // query ring: per frame slot the query ids and the sections each query covered
    private static final int[][] queries = new int[RING][];
    private static final int[] queryCount = new int[RING];
    private static final ArrayList<List<SectionData>> members = new ArrayList<>();
    private static final List<List<List<SectionData>>> slotMembers = new ArrayList<>();
    private static int slot;
    private static int frameSlot = -1;

    private QueryOcclusion() {
    }

    static boolean supported() {
        if (supported == null) {
            supported = TerrainGl.queriesAndConditional();
        }
        return supported;
    }

    /** Marks this frame's candidates (d.qMark == stamp) and writes their boxes grouped by region. */
    static boolean build(ObjectArrayList<RenderSection> list, long frame, double camX, double camY, double camZ,
                         double eyeX, double eyeY, double eyeZ) {
        builtFrame = -1;
        if (program == 0 && !init()) {
            return false;
        }
        collect(frame);
        long st = ++stamp;
        groups = 0;
        int n = list.size();
        int candidates = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int k = 0; k < n; k++) {
                RenderSection s = list.get(k);
                SectionData d = ((TerrainSection) s).antimatter$terrain();
                if (d == null || d.region == null || d.empty()) {
                    continue;
                }
                if (pass == 0) {
                    d.qCandidate = false;
                    boolean fresh = d.visibleHint && frame - d.hintFrame < HINT_FRAMES;
                    if (fresh) {
                        continue;
                    }
                    float[] b = d.unionBounds();
                    if (b == null) {
                        continue;
                    }
                    BlockPos o = s.getOrigin();
                    double near = 0.5;
                    if (eyeX > o.getX() + b[0] - near && eyeX < o.getX() + b[3] + near && eyeY > o.getY() + b[1] - near
                            && eyeY < o.getY() + b[4] + near && eyeZ > o.getZ() + b[2] - near && eyeZ < o.getZ() + b[5] + near) {
                        continue; // the near plane could clip the box: always drawn
                    }
                    d.qCandidate = true;
                    d.qMark = st;
                    Region r = d.region;
                    int oct = octant(d.slot);
                    if (r.qMark[oct] != st) {
                        r.qMark[oct] = st;
                        r.qGroup[oct] = groups++;
                        if (r.qGroup[oct] >= groupCount.length) {
                            groupStart = java.util.Arrays.copyOf(groupStart, groupCount.length * 2);
                            groupFill = java.util.Arrays.copyOf(groupFill, groupCount.length * 2);
                            groupCount = java.util.Arrays.copyOf(groupCount, groupCount.length * 2);
                        }
                        groupCount[r.qGroup[oct]] = 0;
                    }
                    groupCount[r.qGroup[oct]]++;
                    candidates++;
                } else if (d.qCandidate && d.qMark == st) {
                    int g = d.region.qGroup[octant(d.slot)];
                    int at = groupStart[g] + groupFill[g]++;
                    float[] b = d.unionBounds();
                    BlockPos o = s.getOrigin();
                    double x0 = o.getX() + b[0], y0 = o.getY() + b[1], z0 = o.getZ() + b[2];
                    double x1 = o.getX() + b[3], y1 = o.getY() + b[4], z1 = o.getZ() + b[5];
                    double dx = Math.max(Math.max(x0 - eyeX, eyeX - x1), 0);
                    double dy = Math.max(Math.max(y0 - eyeY, eyeY - y1), 0);
                    double dz = Math.max(Math.max(z0 - eyeZ, eyeZ - z1), 0);
                    double pad = 0.0625 + 0.002 * Math.sqrt(dx * dx + dy * dy + dz * dz);
                    long p = boxes + 24L * at;
                    MemoryUtil.memPutFloat(p, (float) (x0 - pad - camX));
                    MemoryUtil.memPutFloat(p + 4, (float) (y0 - pad - camY));
                    MemoryUtil.memPutFloat(p + 8, (float) (z0 - pad - camZ));
                    MemoryUtil.memPutFloat(p + 12, (float) (x1 + pad - camX));
                    MemoryUtil.memPutFloat(p + 16, (float) (y1 + pad - camY));
                    MemoryUtil.memPutFloat(p + 20, (float) (z1 + pad - camZ));
                    members.get(g).add(d);
                }
            }
            if (pass == 0) {
                if (candidates == 0) {
                    builtFrame = frame;
                    frameSlot = -1;
                    return true;
                }
                ensureBoxes(candidates);
                int pos = 0;
                while (members.size() < groups) {
                    members.add(new ArrayList<>());
                }
                for (int g = 0; g < groups; g++) {
                    groupStart[g] = pos;
                    groupFill[g] = 0;
                    pos += groupCount[g];
                    members.set(g, new ArrayList<>(groupCount[g]));
                }
            }
        }
        TerrainGl.bufData(vbo, 24L * candidates, boxes, TerrainGl.STREAM);
        frameSlot = slot++ % RING;
        int[] q = queries[frameSlot];
        if (q == null || q.length < groups) {
            if (q != null) {
                TerrainGl.queriesDelete(q);
            }
            q = queries[frameSlot] = new int[Math.max(64, groups * 2)];
            TerrainGl.queriesCreate(q);
        }
        queryCount[frameSlot] = groups;
        while (slotMembers.size() < RING) {
            slotMembers.add(new ArrayList<>());
        }
        slotMembers.set(frameSlot, new ArrayList<>(members.subList(0, groups)));
        builtFrame = frame;
        return true;
    }

    static boolean candidate(SectionData d) {
        return d.qCandidate && d.qMark == stamp;
    }

    /** Query of a region octant's candidate group this frame (0 = none). */
    static int query(Region r, int oct) {
        if (frameSlot < 0 || r.qMark[oct] != stamp) {
            return 0;
        }
        return queries[frameSlot][r.qGroup[oct]];
    }

    /** Octant of a slot inside its region: 2 x 2 x 2 blocks of 4x2x4 sections. */
    static int octant(int slot) {
        return ((slot & 7) >> 2) | (((slot >> 3) & 7) >> 2) << 1 | (((slot >> 6) & 3) >> 1) << 2;
    }

    /** After phase 1 of the solid layer: one query per region over its candidates' boxes. */
    static void test(TerrainShaders.Variant v, Matrix4f proj, Matrix4f view) {
        if (frameSlot < 0 || groups == 0) {
            return;
        }
        boolean depthMask = TerrainGl.depthWriteMask();
        boolean cull = TerrainGl.cullEnabled();
        v.shader.clear();
        RenderSystem.depthMask(false);
        RenderSystem.colorMask(false, false, false, false);
        RenderSystem.disableCull();
        ProgramManager.glUseProgram(program);
        TerrainGl.viewBlock(viewBuf, VIEW_BINDING, proj, view);
        TerrainGl.vaoBind(vao);
        int[] q = queries[frameSlot];
        for (int g = 0; g < groups; g++) {
            TerrainGl.vaoSetupBoxes(vbo, 24L * groupStart[g]);
            TerrainGl.queryBegin(q[g]);
            TerrainGl.drawBoxes(groupCount[g]);
            TerrainGl.queryEnd();
        }
        TerrainGl.vaoBind(0);
        TerrainGl.unbindBlock(VIEW_BINDING);
        ProgramManager.glUseProgram(0);
        RenderSystem.colorMask(true, true, true, true);
        RenderSystem.depthMask(depthMask);
        if (cull) {
            RenderSystem.enableCull();
        }
        Terrain.forgetApplied();
        Terrain.use(v);
    }

    /** Reads finished queries of earlier frames (never waits) into the sections' hints. */
    private static void collect(long frame) {
        for (int k = 0; k < RING; k++) {
            int s = k;
            if (queries[s] == null || queryCount[s] == 0 || slotMembers.size() <= s) {
                continue;
            }
            int[] q = queries[s];
            int n = queryCount[s];
            if (!TerrainGl.queryReady(q[n - 1])) {
                continue;
            }
            List<List<SectionData>> mem = slotMembers.get(s);
            long hidden = 0;
            for (int g = 0; g < n && g < mem.size(); g++) {
                boolean vis = TerrainGl.queryPassed(q[g]);
                for (SectionData d : mem.get(g)) {
                    if (d.region != null) {
                        d.visibleHint = vis;
                        d.hintFrame = frame;
                    }
                    if (!vis) {
                        hidden++;
                    }
                }
            }
            queryCount[s] = 0;
            Terrain.STATS.frameCulled += hidden;
        }
    }

    private static final String VSH = """
            #version 330 core
            layout(location = 0) in vec3 BoxMin;
            layout(location = 1) in vec3 BoxMax;
            layout(std140) uniform AmBoxView { mat4 ProjMat; mat4 ModelViewMat; };
            const int CORNER[36] = int[36](0,2,1, 1,2,3, 4,5,6, 5,7,6, 0,1,4, 1,5,4, 2,6,3, 3,6,7, 0,4,2, 2,4,6, 1,3,5, 3,7,5);
            void main() {
                int c = CORNER[gl_VertexID];
                vec3 p = vec3((c & 1) != 0 ? BoxMax.x : BoxMin.x, (c & 2) != 0 ? BoxMax.y : BoxMin.y, (c & 4) != 0 ? BoxMax.z : BoxMin.z);
                gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
            }
            """;
    private static final String FSH = """
            #version 330 core
            layout(location = 0) out vec4 fragColor;
            void main() {
                fragColor = vec4(0.0);
            }
            """;

    private static boolean init() {
        try {
            program = TerrainGl.program(VSH, FSH);
            TerrainGl.blockBinding(program, "AmBoxView", VIEW_BINDING);
            vao = TerrainGl.vaoCreate();
            vbo = TerrainGl.bufCreate();
            viewBuf = TerrainGl.bufCreate();
            Log.info("Terrain: occlusion test ready (GL 3.3 queries and conditional rendering, per region octant)");
            return true;
        } catch (Throwable t) {
            Log.warn("Terrain: query occlusion unavailable: " + t);
            supported = false;
            return false;
        }
    }

    private static void ensureBoxes(int n) {
        if (n > boxCap) {
            int c = Math.max(n * 2, 1024);
            boxes = MemoryUtil.nmemRealloc(boxes, 24L * c);
            boxCap = c;
        }
    }

    static void delete() {
        if (program != 0) {
            TerrainGl.programDelete(program);
            TerrainGl.vaoDelete(vao);
            TerrainGl.bufDelete(vbo);
            TerrainGl.bufDelete(viewBuf);
            for (int i = 0; i < RING; i++) {
                if (queries[i] != null) {
                    TerrainGl.queriesDelete(queries[i]);
                    queries[i] = null;
                }
                queryCount[i] = 0;
            }
            slotMembers.clear();
            program = 0;
        }
        builtFrame = -1;
        frameSlot = -1;
    }
}
