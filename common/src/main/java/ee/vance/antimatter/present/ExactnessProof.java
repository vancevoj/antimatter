package ee.vance.antimatter.present;

import ee.vance.antimatter.gpu.CommandEncoder;
import ee.vance.antimatter.gpu.GpuBuffer;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.GpuException;
import ee.vance.antimatter.gpu.GpuFence;
import ee.vance.antimatter.gpu.GpuFormat;
import ee.vance.antimatter.gpu.GpuTexture;
import ee.vance.antimatter.gpu.Pipeline;
import ee.vance.antimatter.gpu.PipelineDesc;
import ee.vance.antimatter.gpu.RenderPass;
import ee.vance.antimatter.gpu.RenderTarget;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Runtime proof that drawing into the window's back buffer gives the same pixels as drawing into the main target.
 *
 * <p>Same formats are necessary but not sufficient: GL only promises identical results for identical framebuffer
 * state, and drivers may store window surfaces flipped (then the fill rule tie-break on edges through pixel centers
 * flips too) or round differently. So this renders one test pattern into a 64x64 corner of both and compares:
 * <ul>
 *   <li>a mesh of triangles whose every edge (horizontal, vertical, diagonal) runs exactly through pixel centers,
 *       one color per triangle: catches any fill rule difference;</li>
 *   <li>two nearly coplanar slanted quads with depth test LESS: the winner per pixel is decided by depth
 *       quantization, so any depth precision or rounding difference shows;</li>
 *   <li>colors at exact half steps (k + 0.5) / 255 and a blended layer on top: catches rounding differences.</li>
 * </ul>
 * Run on the render thread at the start of a frame that will clear both targets anyway.
 *
 * <p>Through the GPU layer: three pipelines with explicit state over one portable shader
 * ({@code shaders/gpu/present_proof}), one 64x64 pass per target, readback into a mapped buffer behind a fence. The
 * GL backend restores vanilla's state from its caches, no queries. GL only by nature (the window is a render target
 * only on GL); on 26.x this proof and the feature have no counterpart.
 */
final class ExactnessProof {
    static final int SIZE = 64;

    private ExactnessProof() {
    }

    /**
     * A scratch target allocated exactly like vanilla's main target, at its full size (RGBA8 color texture, unsized
     * depth texture from float data, or the NeoForge depth-stencil variant), so the proof never touches the real main
     * target. Full size matters: some drivers shade gl_FragCoord differently in targets of another height. The caller
     * checks its attachments equal the main target's.
     */
    static RenderTarget scratch(GpuDevice d, int width, int height, boolean stencil) {
        int use = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
        GpuTexture color = d.createTexture("present proof color", use, GpuFormat.RGBA8, width, height);
        GpuTexture depth = d.createTexture("present proof depth", use, stencil ? GpuFormat.DEPTH32F_STENCIL8 : GpuFormat.DEPTH_VANILLA,
                width, height);
        return d.createTarget("present proof", color, depth);
    }

    static void free(RenderTarget scratch) {
        scratch.close();
        scratch.color().close();
        scratch.depth().close();
    }

    private static PipelineDesc desc(String name) {
        return PipelineDesc.of(name, "present_proof").stride(28)
                .attrib(0, "Position", PipelineDesc.VertexFormat.FLOAT3, 0)
                .attrib(1, "Color", PipelineDesc.VertexFormat.FLOAT4, 12)
                .cull(false);
    }

    /** Returns null when the window and the scratch target render the pattern identically, else what differs. */
    static String run(GpuDevice d, RenderTarget scratch) {
        Pipeline edges = null;
        Pipeline depth = null;
        Pipeline blend = null;
        GpuBuffer vbo = null;
        GpuBuffer readback = null;
        GpuFence fence = null;
        ByteBuffer px = null;
        try {
            try {
                // Pass 1: the edge mesh, no depth. Pass 2: two nearly coplanar quads, depth decides. Pass 3: blended layer.
                edges = d.createPipeline(desc("present proof edges").depth(null, true));
                depth = d.createPipeline(desc("present proof depth").depth(PipelineDesc.CompareOp.LESS, true));
                blend = d.createPipeline(desc("present proof blend").depth(null, true).blend(PipelineDesc.Blend.TRANSLUCENT));
            } catch (GpuException e) {
                return "test shader did not compile";
            }
            float[] mesh = mesh();
            ByteBuffer data = MemoryUtil.memAlloc(mesh.length * 4);
            data.asFloatBuffer().put(mesh);
            try {
                vbo = d.createBuffer("present proof mesh", GpuBuffer.USAGE_VERTEX, data);
            } finally {
                MemoryUtil.memFree(data);
            }
            int n = SIZE * SIZE * 4;
            readback = d.createBuffer("present proof readback", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, 2L * n);
            CommandEncoder enc = d.encoder();
            int vertices = mesh.length / 7;
            draw(enc, d.windowTarget(), vbo, edges, depth, blend, vertices);
            enc.readPixels(d.windowTarget(), 0, 0, SIZE, SIZE, readback, 0);
            draw(enc, scratch, vbo, edges, depth, blend, vertices);
            enc.readPixels(scratch, 0, 0, SIZE, SIZE, readback, n);
            fence = d.createFence();
            enc.signal(fence);
            fence.await(2_000_000_000L);
            px = readback.map(true, false);
            ByteBuffer a = MemoryUtil.memSlice(px, 0, n);
            ByteBuffer b = MemoryUtil.memSlice(px, n, n);
            // Quadrants: bottom-left edges, bottom-right depth, top-left blending over edges, top-right all three.
            int[] q = new int[4];
            int diff = 0;
            for (int i = 0; i < n; i += 4) {
                // RGB only: the window's alpha is never shown and vanilla's blit does not copy it either.
                if (a.get(i) != b.get(i) || a.get(i + 1) != b.get(i + 1) || a.get(i + 2) != b.get(i + 2)) {
                    int x = (i / 4) % SIZE;
                    int y = (i / 4) / SIZE;
                    q[(x >= SIZE / 2 ? 1 : 0) + (y >= SIZE / 2 ? 2 : 0)]++;
                    diff++;
                }
            }
            if (diff == 0) {
                return null;
            }
            return String.format("the driver draws the window differently from a framebuffer object (%d of %d test pixels differ: edges %d, depth %d, blending %d, all %d)",
                    diff, SIZE * SIZE, q[0], q[1], q[2], q[3]);
        } finally {
            if (px != null) {
                readback.unmap();
            }
            close(fence);
            close(readback);
            close(vbo);
            close(blend);
            close(depth);
            close(edges);
        }
    }

    private static void close(AutoCloseable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void draw(CommandEncoder enc, RenderTarget target, GpuBuffer vbo, Pipeline edges, Pipeline depth, Pipeline blend,
                             int vertices) {
        RenderPass p = enc.beginPass(target, 0, 0, SIZE, SIZE, CommandEncoder.CLEAR_COLOR | CommandEncoder.CLEAR_DEPTH, 0, 0, 0, 0, 1f);
        int meshVerts = vertices - 18;
        p.setPipeline(edges);
        p.setVertexBuffer(vbo, 0);
        p.draw(0, meshVerts);
        p.setPipeline(depth);
        p.setVertexBuffer(vbo, 0);
        p.draw(meshVerts, 12);
        p.setPipeline(blend);
        p.setVertexBuffer(vbo, 0);
        p.draw(meshVerts + 12, 6);
        p.end();
    }

    /** Vertex data: x y z r g b a. */
    private static float[] mesh() {
        int cells = 8;
        int step = SIZE / cells;
        float[] v = new float[(cells * cells * 6 + 12 + 6) * 7];
        int o = 0;
        int id = 1;
        for (int cy = 0; cy < cells; cy++) {
            for (int cx = 0; cx < cells; cx++) {
                // Corners on pixel centers: every edge passes exactly through pixel centers.
                float x0 = ndc(cx * step + 0.5f);
                float x1 = ndc(Math.min(SIZE - 1, (cx + 1) * step) + 0.5f);
                float y0 = ndc(cy * step + 0.5f);
                float y1 = ndc(Math.min(SIZE - 1, (cy + 1) * step) + 0.5f);
                boolean flip = ((cx + cy) & 1) == 0;
                float r1 = (id++ & 255) / 255f;
                float r2 = (id++ & 255) / 255f;
                if (flip) {
                    o = vert(v, o, x0, y0, 0, r1, 0.25f, 0, 1);
                    o = vert(v, o, x1, y0, 0, r1, 0.25f, 0, 1);
                    o = vert(v, o, x1, y1, 0, r1, 0.25f, 0, 1);
                    o = vert(v, o, x0, y0, 0, r2, 0.75f, 0, 1);
                    o = vert(v, o, x1, y1, 0, r2, 0.75f, 0, 1);
                    o = vert(v, o, x0, y1, 0, r2, 0.75f, 0, 1);
                } else {
                    o = vert(v, o, x0, y0, 0, r1, 0.25f, 0, 1);
                    o = vert(v, o, x1, y0, 0, r1, 0.25f, 0, 1);
                    o = vert(v, o, x0, y1, 0, r1, 0.25f, 0, 1);
                    o = vert(v, o, x1, y0, 0, r2, 0.75f, 0, 1);
                    o = vert(v, o, x1, y1, 0, r2, 0.75f, 0, 1);
                    o = vert(v, o, x0, y1, 0, r2, 0.75f, 0, 1);
                }
            }
        }
        // Two slanted quads crossing at a shallow angle across the whole patch.
        o = quad(v, o, -0.2f, 0.6f, -0.2f, 0.6f, 0.9f, 0.1f, 0.5f);
        o = quad(v, o, -0.2f + 1e-7f, 0.6f - 3e-7f, -0.2f + 2e-7f, 0.6f - 1e-7f, 0.1f, 0.9f, 0.5f);
        // Blended layer with exact half step alpha, top half only (over both the edge and the depth test).
        float al = 128.5f / 255f;
        o = vert(v, o, -1, 0, 0, 0.3f, 0.6f, 1, al);
        o = vert(v, o, 1, 0, 0, 0.3f, 0.6f, 1, al);
        o = vert(v, o, 1, 1, 0, 0.3f, 0.6f, 1, al);
        o = vert(v, o, -1, 0, 0, 0.3f, 0.6f, 1, al);
        o = vert(v, o, 1, 1, 0, 0.3f, 0.6f, 1, al);
        vert(v, o, -1, 1, 0, 0.3f, 0.6f, 1, al);
        return v;
    }

    /** Quad over the patch with depth z00 at bottom-left, z10 bottom-right, z01 top-left, z11 top-right. */
    private static int quad(float[] v, int o, float z00, float z11, float z10, float z01, float r, float g, float b) {
        // Right half only (x from 0 to 1), so the left half keeps the pure edge test.
        o = vert(v, o, 0, -1, z00, r, g, b, 1);
        o = vert(v, o, 1, -1, z10, r, g, b, 1);
        o = vert(v, o, 1, 1, z11, r, g, b, 1);
        o = vert(v, o, 0, -1, z00, r, g, b, 1);
        o = vert(v, o, 1, 1, z11, r, g, b, 1);
        return vert(v, o, 0, 1, z01, r, g, b, 1);
    }

    private static float ndc(float px) {
        return px / SIZE * 2f - 1f;
    }

    private static int vert(float[] v, int o, float x, float y, float z, float r, float g, float b, float a) {
        v[o] = x;
        v[o + 1] = y;
        v[o + 2] = z;
        v[o + 3] = r;
        v[o + 4] = g;
        v[o + 5] = b;
        v[o + 6] = a;
        return o + 7;
    }
}
