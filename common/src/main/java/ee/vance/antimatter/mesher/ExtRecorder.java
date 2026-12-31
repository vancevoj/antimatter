package ee.vance.antimatter.mesher;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.mixin.shaders.ShadersBufferBuilderAccess;
import ee.vance.antimatter.terrain.ExtVertex;
import ee.vance.antimatter.terrain.TerrainMesh;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.lwjgl.system.MemoryUtil;

/**
 * What a selected shader pack reads beyond vanilla's vertex, recorded during a section compile: which block wrote each
 * quad (block ids, offsets to the block centre) and each vertex's colour without face shade and without smooth
 * lighting, plus the smooth lighting alone. Vanilla's 32 bytes are never touched. Works on every path that writes into
 * the compile's BufferBuilders (the fast mesher, vanilla's compile, vanilla's per-block code): before a block its
 * layers' vertex counts are noted, after it every new vertex is that block's. Nothing runs unless a pack is selected
 * that reads the extended vertex. One per worker thread; a compile is never reentrant.
 */
public final class ExtRecorder {
    private static final ThreadLocal<ExtRecorder> REC = ThreadLocal.withInitial(ExtRecorder::new);

    private ShaderBridge.TerrainVertex tv;
    private BufferBuilder[] bbs = new BufferBuilder[8];
    private int[] mark = new int[8];
    /** Per builder: runs of (first vertex, end vertex, pos word, material word). */
    private int[][] runs = new int[8][];
    private int[] runLen = new int[8];
    /** Per builder: the extended colour of every vertex (r | g << 8 | b << 16 | ao << 24), 0 = not recorded. */
    private int[][] colors = new int[8][];
    /** Per builder slot: colours at indices below this may be set (cleared before the slot is used again). */
    private int[] dirty = new int[8];
    /**
     * Per builder: for a layer-move copy's vertex, its real corner as the offset to the block centre in 1/64 block
     * (x | y << 8 | z << 16 as bytes, bit 24 set); 0 for every other vertex. Null until a builder gets a copy.
     */
    private int[][] offsets = new int[8][];
    private int[] offsetsDirty = new int[8];
    private int n;
    /** The pack draws blocks in another layer, and this section gets their copies. */
    private boolean copies;
    private boolean quiet;

    private ExtRecorder() {
    }

    /** Compile start: the recorder when the extended vertex is wanted, else null (and nothing is recorded). */
    public static ExtRecorder begin() {
        ShaderBridge.TerrainVertex tv = ShaderBridge.terrainVertex();
        ExtRecorder r = REC.get();
        r.reset();
        if (tv == null || r.quiet) {
            return null;
        }
        r.tv = tv;
        // one answer for the whole section: it says at the end whether its copies in other layers are there
        r.copies = tv.layers() != null && ee.vance.antimatter.terrain.Terrain.extActive();
        return r;
    }

    /** This thread records nothing until it is said again with false: a section built only to be compared, not to be drawn. */
    static void quiet(boolean on) {
        REC.get().quiet = on;
    }

    /** The recorder of the compile running on this thread, or null. */
    public static ExtRecorder current() {
        ExtRecorder r = REC.get();
        return r.tv != null ? r : null;
    }

    /** Compile end: nothing kept. */
    public static void end() {
        REC.get().reset();
    }

    private void reset() {
        for (int i = 0; i < n; i++) {
            bbs[i] = null;
            runLen[i] = 0;
        }
        n = 0;
        tv = null;
    }

    static int vertices(BufferBuilder bb) {
        return ((ShadersBufferBuilderAccess) bb).antimatter$shadersVertices();
    }

    private int find(BufferBuilder bb) {
        for (int i = 0; i < n; i++) {
            if (bbs[i] == bb) {
                return i;
            }
        }
        return -1;
    }

    /** A layer builder the compile opened (vertices it already has are nobody's). */
    public void track(BufferBuilder bb) {
        if (find(bb) >= 0) {
            return;
        }
        if (n == bbs.length) {
            int c = n * 2;
            bbs = java.util.Arrays.copyOf(bbs, c);
            mark = java.util.Arrays.copyOf(mark, c);
            runs = java.util.Arrays.copyOf(runs, c);
            runLen = java.util.Arrays.copyOf(runLen, c);
            colors = java.util.Arrays.copyOf(colors, c);
            dirty = java.util.Arrays.copyOf(dirty, c);
            offsets = java.util.Arrays.copyOf(offsets, c);
            offsetsDirty = java.util.Arrays.copyOf(offsetsDirty, c);
        }
        bbs[n] = bb;
        mark[n] = vertices(bb);
        runLen[n] = 0;
        if (colors[n] != null && dirty[n] > 0) {
            java.util.Arrays.fill(colors[n], 0, Math.min(dirty[n], colors[n].length), 0);
        }
        dirty[n] = 0;
        if (offsets[n] != null && offsetsDirty[n] > 0) {
            java.util.Arrays.fill(offsets[n], 0, Math.min(offsetsDirty[n], offsets[n].length), 0);
        }
        offsetsDirty[n] = 0;
        n++;
    }

    /** Before a block: the vertex count of every builder so far. */
    public void snap() {
        for (int i = 0; i < n; i++) {
            mark[i] = vertices(bbs[i]);
        }
    }

    /**
     * After a block's fluid (or model) was written: new vertices belong to it. {@code x, y, z}: any coordinates of the
     * block (taken modulo 16). Fluid vertices get the fluid's tint as their colour (fluids have no smooth lighting).
     */
    public boolean commit(int x, int y, int z, BlockState state, boolean fluid, BlockAndTintGetter level, BlockPos pos) {
        return commit(x, y, z, state, fluid, level, pos, 0);
    }

    /**
     * As above, with a layer move ({@link ExtVertex#MOVED} for a block the pack draws in another layer,
     * {@link ExtVertex#MOVED_COPY} for its copy there). True when the block wrote any vertex.
     */
    public boolean commit(int x, int y, int z, BlockState state, boolean fluid, BlockAndTintGetter level, BlockPos pos, int move) {
        int posWord = (x & 15) | (y & 15) << 4 | (z & 15) << 8 | ExtVertex.HAS_POS;
        int mat = -1;
        int tint = 0;
        boolean wrote = false;
        for (int i = 0; i < n; i++) {
            int v = vertices(bbs[i]);
            if (v > mark[i]) {
                wrote = true;
                if (mat == -1) {
                    mat = material(state, fluid) | (move & 3) << 24;
                    if (fluid) {
                        tint = fluidColor(state.getFluidState(), level, pos);
                    }
                }
                add(i, mark[i], v, posWord, mat);
                if (move == ExtVertex.MOVED_COPY) {
                    collapse(i, mark[i], v, x & 15, y & 15, z & 15);
                }
                if (fluid) {
                    int[] c = colorsFor(i, v);
                    for (int k = mark[i]; k < v; k++) {
                        if (c[k] == 0) {
                            c[k] = tint;
                        }
                    }
                }
                mark[i] = v;
            }
        }
        return wrote;
    }

    /**
     * A layer-move copy just written (vertices {@code from} to {@code to} of builder {@code i}): every corner is moved
     * onto the block centre, so the copy has no area for vanilla's shaders (shaders off, and every path that draws these
     * meshes without the pack), and its real corner is kept as the offset from the centre for the pack's programs.
     */
    private void collapse(int i, int from, int to, int bx, int by, int bz) {
        BufferBuilder bb = bbs[i];
        ShadersBufferBuilderAccess acc = (ShadersBufferBuilderAccess) bb;
        int size = acc.antimatter$shadersFormat().getVertexSize();
        int count = vertices(bb);
        long last = acc.antimatter$shadersVertexPointer();
        if (size != 32 || last <= 0 || to > count) {
            return; // not a BLOCK builder: never a copy
        }
        long base = last - (long) (count - 1) * size;
        offsetsDirty[i] = Math.max(offsetsDirty[i], to);
        int[] o = offsets[i];
        if (o == null || o.length < to) {
            int cap = Math.max(1024, Integer.highestOneBit(Math.max(1, to) - 1) << 1);
            o = o == null ? new int[cap] : java.util.Arrays.copyOf(o, cap);
            offsets[i] = o;
        }
        float cx = bx + 0.5f, cy = by + 0.5f, cz = bz + 0.5f;
        for (int k = from; k < to; k++) {
            long p = base + (long) k * size;
            int ox = off(cx - MemoryUtil.memGetFloat(p));
            int oy = off(cy - MemoryUtil.memGetFloat(p + 4));
            int oz = off(cz - MemoryUtil.memGetFloat(p + 8));
            o[k] = (ox & 0xFF) | (oy & 0xFF) << 8 | (oz & 0xFF) << 16 | 1 << 24;
            MemoryUtil.memPutFloat(p, cx);
            MemoryUtil.memPutFloat(p + 4, cy);
            MemoryUtil.memPutFloat(p + 8, cz);
        }
    }

    private static int off(float d) {
        return Math.max(-128, Math.min(127, Math.round(d * 64f)));
    }

    /**
     * The layer the pack draws this block's model in instead of its own (block.properties {@code layer.*}), or null.
     * Only while a pack that moves layers is selected; then the model is written twice: in its own layer as vanilla
     * has it, and as a copy in this one.
     */
    public RenderType movedLayer(BlockState state) {
        return copies ? ShaderBridge.layerType(tv.layer(state)) : null;
    }

    /**
     * The four vertices a model quad just wrote at the end of {@code bb}: their extended colours. {@code vertexColors}:
     * the quad's own vertex colours (ABGR as in the quad data), {@code red..blue}: the tint, {@code brightness}: vanilla's
     * per-vertex brightness (smooth lighting times face shade), {@code shade}: the face shade vanilla multiplied in.
     */
    public void quad(BufferBuilder bb, int[] quadData, float red, float green, float blue, float b0, float b1, float b2, float b3, float shade) {
        int i = find(bb);
        if (i < 0) {
            return;
        }
        int end = vertices(bb);
        int[] c = colorsFor(i, end);
        int at = end - 4;
        if (at < 0) {
            return;
        }
        c[at] = color(quadData[3], red, green, blue, b0, shade);
        c[at + 1] = color(quadData[11], red, green, blue, b1, shade);
        c[at + 2] = color(quadData[19], red, green, blue, b2, shade);
        c[at + 3] = color(quadData[27], red, green, blue, b3, shade);
    }

    /** One vertex: vanilla's colour arithmetic with brightness 1 (putBulkData, readAlpha), the smooth lighting alone in alpha. */
    static int color(int col, float red, float green, float blue, float brightness, float shade) {
        int r = (int) ((float) (col & 255) * 1.0F * red) & 0xFF;
        int g = (int) ((float) (col >> 8 & 255) * 1.0F * green) & 0xFF;
        int b = (int) ((float) (col >> 16 & 255) * 1.0F * blue) & 0xFF;
        float ao = shade > 0.0F ? brightness / shade : brightness;
        int a = Math.max(1, Math.min(255, (int) (ao * 255.0F + 0.5F)));
        return r | g << 8 | b << 16 | a << 24;
    }

    /** A fluid's colour as vanilla writes it with every face shade 1 (setColor(float) of the tint), no smooth lighting. */
    private static int fluidColor(FluidState fs, BlockAndTintGetter level, BlockPos pos) {
        int t;
        try {
            t = net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions.of(fs).getTintColor(fs, level, pos);
        } catch (Throwable e) {
            t = -1;
        }
        int r = (int) (1.0F * ((float) (t >> 16 & 0xFF) / 255.0F) * 255.0F) & 0xFF;
        int g = (int) (1.0F * ((float) (t >> 8 & 0xFF) / 255.0F) * 255.0F) & 0xFF;
        int b = (int) (1.0F * ((float) (t & 0xFF) / 255.0F) * 255.0F) & 0xFF;
        return r | g << 8 | b << 16 | 255 << 24;
    }

    private int[] colorsFor(int i, int vertices) {
        dirty[i] = Math.max(dirty[i], vertices);
        int[] c = colors[i];
        if (c == null || c.length < vertices) {
            int cap = Math.max(1024, Integer.highestOneBit(Math.max(1, vertices) - 1) << 1);
            c = c == null ? new int[cap] : java.util.Arrays.copyOf(c, cap);
            colors[i] = c;
        }
        return c;
    }

    private int material(BlockState state, boolean fluid) {
        BlockState idState = state;
        if (fluid) {
            FluidState fs = state.getFluidState();
            idState = fs.createLegacyBlock(); // a waterlogged block's water surface is water
        }
        return ExtVertex.material(tv.blockId(idState), fluid, idState.getLightEmission());
    }

    private void add(int i, int from, int to, int pos, int mat) {
        int[] r = runs[i];
        int len = runLen[i];
        if (r == null || len + 4 > r.length) {
            r = r == null ? new int[256] : java.util.Arrays.copyOf(r, r.length * 2);
            runs[i] = r;
        }
        r[len] = from;
        r[len + 1] = to;
        r[len + 2] = pos;
        r[len + 3] = mat;
        runLen[i] = len + 4;
    }

    /**
     * The builder was built into {@code md}: its quads' blocks and its vertices' colours go with the mesh (to the
     * store's upload). Layout: 2 words per quad (pos, material), then one colour per vertex ({@link ExtVertex}).
     */
    public void attach(BufferBuilder bb, MeshData md) {
        if (md == null || !(md instanceof TerrainMesh tm)) {
            return;
        }
        int vertices = md.drawState().vertexCount();
        int quads = vertices / 4;
        int fi = find(bb);
        boolean moved = fi >= 0 && offsets[fi] != null && offsetsDirty[fi] > 0;
        // 2 words per quad, a colour per vertex, and with layer-move copies the real corner of every vertex
        int[] info = new int[quads * 2 + vertices * (moved ? 2 : 1)];
        int none = ExtVertex.material(-1, false, 0);
        for (int q = 0; q < quads; q++) {
            info[2 * q + 1] = none;
        }
        int i = find(bb);
        int copyVertices = 0;
        if (i >= 0) {
            int[] r = runs[i];
            for (int k = 0; k < runLen[i]; k += 4) {
                if ((r[k + 3] >>> 24 & 3) == ExtVertex.MOVED_COPY) {
                    copyVertices += Math.max(0, Math.min(r[k + 1], vertices) - r[k]);
                }
                int q0 = r[k] >> 2;
                int q1 = Math.min(quads, (r[k + 1] + 3) >> 2);
                for (int q = q0; q < q1; q++) {
                    info[2 * q] = r[k + 2];
                    info[2 * q + 1] = r[k + 3];
                }
            }
            int[] c = colors[i];
            if (c != null) {
                System.arraycopy(c, 0, info, quads * 2, Math.min(vertices, c.length));
                java.util.Arrays.fill(c, 0, Math.min(dirty[i], c.length), 0);
                dirty[i] = 0;
            }
            int[] o = offsets[i];
            if (moved) {
                System.arraycopy(o, 0, info, quads * 2 + vertices, Math.min(vertices, o.length));
                java.util.Arrays.fill(o, 0, Math.min(offsetsDirty[i], o.length), 0);
                offsetsDirty[i] = 0;
            }
        }
        tm.antimatter$ext(info);
        // built before the store kept the pack's stream: the copies in other layers are missing
        tm.antimatter$extFor(copies || tv.layers() == null ? tv : null);
        tm.antimatter$copiesOnly(vertices > 0 && copyVertices >= vertices);
    }
}
