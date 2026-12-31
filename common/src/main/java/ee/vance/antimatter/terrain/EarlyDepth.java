package ee.vance.antimatter.terrain;

import com.google.common.hash.Hashing;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.gpu.Gpu;
import ee.vance.antimatter.gpu.RenderTarget;
import ee.vance.antimatter.probe.Watch;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.neoforged.neoforge.client.GlStateBackup;
import org.joml.Matrix4fc;
import org.joml.Vector4f;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Draw a nearer opaque section before the solids it could hide. A depth tie can pick up the color of the
 * last fragment, so crossing even one overlapping interval is forbidden. Only the order of reading the
 * solid template changes. Clear the count of a solid outside the real viewport, keeping its command slot.
 * Face patches, page bindings and every other layer retain their original indices.
 */
final class EarlyDepth {
    private static final int LOOK_BACK = 32;
    private static final double TURN = 1.0 / 32;
    private static final double MOVE = 2;
    private static final double BOB = 0.25;
    private final Vector4f[] sides = {new Vector4f(), new Vector4f(), new Vector4f(), new Vector4f()};
    private final Vector4f plane = new Vector4f();
    private final GlStateBackup state = new GlStateBackup();
    private com.mojang.blaze3d.pipeline.RenderTarget target;
    private RenderTarget main;
    private int depth;
    private boolean supported;
    private double x, y, z, wx, wy, wz;
    private boolean cached;
    private int[] positions = new int[0];
    private int[] committed = new int[0];
    private boolean[] candidateOutside = new boolean[0];
    private double[] low = new double[0];
    private long builds, promotions, skipped;
    /** Null means the original template, all counts unchanged. */
    int[] order;
    boolean[] outside = new boolean[0];

    /** Identify the actual preprocessed shader pair once, including changes made after resource lookup. */
    static boolean originalSolid(String vertex, String fragment) {
        return originalTerrainVertex(vertex)
                && Hashing.sha256().hashString(fragment, StandardCharsets.UTF_8).toString()
                .equals("1e43afc85435288334e57f9323ffe9da244469c84b08912aec713d15a32a781d");
    }

    static boolean originalTerrainVertex(String vertex) {
        return Hashing.sha256().hashString(vertex, StandardCharsets.UTF_8).toString()
                .equals("d3e3a6a1ce7cdf89c8d9f488e01ee48f523198bda11d7a6ac2893d941d8bebcb");
    }

    boolean eligible() {
        TerrainShaders.Variant shader = TerrainShaders.current(Terrain.solidIndex);
        if (shader == null || !shader.vanillaSolid || shader.from != GameRenderer.getRendertypeSolidShader()
                || ShaderBridge.packActive() || !Terrain.eyeExact()) return false;
        RenderSystem.backupGlState(state); // reads vanilla's own cache
        if (!opaque(state)) return false;
        var t = Minecraft.getInstance().getMainRenderTarget();
        if (!t.useDepth || t.frameBufferId <= 0) return false;
        var device = Gpu.device();
        if (target != t) {
            target = t;
            main = device.vanillaTarget(t);
            depth = -1;
        }
        var guest = device.guest();
        if (guest == null || !guest.drawsWhole(main) || t.getDepthTextureId() <= 0) return false;
        if (depth != t.getDepthTextureId()) {
            depth = t.getDepthTextureId();
            var format = device.describe(main);
            supported = format.depthBits() >= 24 && format.samples() == 0;
        }
        return supported;
    }

    static boolean opaque(GlStateBackup s) {
        final int lequal = 515, keep = 7680;
        return s.depthEnabled && s.depthMask && s.depthFunc == lequal && !s.blendEnabled
                && !s.colorLogicEnabled && !s.polyOffsetFillEnabled && !s.polyOffsetLineEnabled
                && s.stencilZFail == keep && s.stencilZPass == keep && s.stencilFail == keep;
    }

    /**
     * Ordinary perspective, including view bob: clip Z = a W - b, b near 0.1. Increasing W strictly
     * increases depth. Reject oblique, mirrored (via eyeExact), reversed and unusual scale projections.
     */
    static boolean perspective(Matrix4fc m) {
        if (!m.isFinite()) return false;
        double x = m.m03(), y = m.m13(), z = m.m23();
        double norm = x * x + y * y + z * z;
        if (Math.abs(norm - 1) > 0.001 || Math.abs(m.m33()) > 2) return false;
        double a = (x * m.m02() + y * m.m12() + z * m.m22()) / norm;
        double b = a * m.m33() - m.m32();
        return a > 0.999 && a < 1.01 && b > 0.09 && b < 0.11
                && Math.abs(a * x - m.m02()) < 1e-6 && Math.abs(a * y - m.m12()) < 1e-6
                && Math.abs(a * z - m.m22()) < 1e-6;
    }

    private boolean sameSides(Matrix4fc matrix) {
        for (int side = 0; side < sides.length; side++) {
            Vector4f p = matrix.frustumPlane(side, plane);
            Vector4f a = sides[side];
            if (!(Math.abs(a.x - p.x) + Math.abs(a.y - p.y) + Math.abs(a.z - p.z) <= TURN
                    && Math.abs(a.w - p.w) <= BOB)) return false;
        }
        return true;
    }

    /** Maximum signed distance over the box. A single separating plane is enough. */
    private boolean clipped(double cx, double cy, double cz, double hx, double hy, double hz, double slack) {
        for (Vector4f p : sides) {
            double center = p.x * cx + p.y * cy + p.z * cz + p.w;
            double extent = Math.abs(p.x) * hx + Math.abs(p.y) * hy + Math.abs(p.z) * hz;
            if (center + extent < -slack) return true;
        }
        return false;
    }

    /** True if the two solid phases must be written again, including on a return to original order. */
    boolean clear() {
        boolean changed = order != null;
        cached = false;
        order = null;
        return changed;
    }

    boolean update(Matrix4fc m, double cx, double cy, double cz, boolean rebuilt,
                   int size, int batches, int[] starts, int[] lengths, int[] sections, int[] counts,
                   int[] ox, int[] oy, int[] oz, boolean[] known, float[] bounds) {
        if (size < 2 || !perspective(m) || !Double.isFinite(cx + cy + cz)) return clear();
        double dx = cx - x, dy = cy - y, dz = cz - z;
        if (!rebuilt && cached && dx * dx + dy * dy + dz * dz <= MOVE * MOVE
                && Math.abs(m.m03() - wx) + Math.abs(m.m13() - wy) + Math.abs(m.m23() - wz) <= TURN
                && sameSides(m)) {
            return false;
        }
        for (int side = 0; side < sides.length; side++) {
            if (!m.frustumPlane(side, sides[side]).isFinite()) return clear();
        }
        x = cx;
        y = cy;
        z = cz;
        wx = m.m03();
        wy = m.m13();
        wz = m.m23();
        cached = true;
        if (positions.length < size) {
            positions = new int[size * 2];
            committed = new int[size * 2];
            low = new double[size * 2];
            outside = new boolean[size * 2];
            candidateOutside = new boolean[size * 2];
            rebuilt = true;
        }
        int moved = 0, hidden = 0;
        for (int batch = 0; batch < batches; batch++) {
            int start = starts[batch];
            int end = start + lengths[batch];
            for (int pos = start; pos < end; pos++) {
                int i = sections[pos];
                // Default to an immovable barrier. Multi-command sections must stay contiguous.
                candidateOutside[pos] = false;
                positions[pos] = pos;
                low[pos] = Double.NEGATIVE_INFINITY;
                if (counts[i] != 1 || !known[i]) continue;
                int k = 6 * i;
                double hx = (bounds[k + 3] - (double) bounds[k]) * 0.5;
                double hy = (bounds[k + 4] - (double) bounds[k + 1]) * 0.5;
                double hz = (bounds[k + 5] - (double) bounds[k + 2]) * 0.5;
                if (!(hx >= 0 && hy >= 0 && hz >= 0 && bounds[k] >= -8 && bounds[k + 3] <= 24
                        && bounds[k + 1] >= -8 && bounds[k + 4] <= 24 && bounds[k + 2] >= -8 && bounds[k + 5] <= 24)) continue;
                double bx = ox[i] - x + bounds[k] + hx;
                double by = oy[i] - y + bounds[k + 1] + hy;
                double bz = oz[i] - z + bounds[k + 2] + hz;
                double rx = Math.abs(bx) + hx, ry = Math.abs(by) + hy, rz = Math.abs(bz) + hz;
                double max = Math.max(rx, Math.max(ry, rz));
                if (max > 1024) continue;
                double slack = 0.125 + TURN * max;
                // The graph expands its frustum and uses whole sections. The mesh may be completely
                // outside a side plane even allowing for a turn, a camera translation and bob.
                if (clipped(bx, by, bz, hx, hy, hz, slack + MOVE + BOB)) {
                    candidateOutside[pos] = true;
                    hidden++;
                    continue;
                }
                // Translation shifts every W equally. Turning changes the dot product by at most TURN
                // times the largest coordinate. The last term allows for transform and depth rounding:
                // window depth changes by b/(2 W^2) per block. Bound W by the sum of axis extents,
                // including motion and bob, and widen each end by more than 32 depth units at 24 bits.
                double radius = rx + ry + rz + 2 * MOVE + 2;
                double center = wx * bx + wy * by + wz * bz;
                double extent = Math.abs(wx) * hx + Math.abs(wy) * hy + Math.abs(wz) * hz;
                double pad = extent + slack + radius * radius / 16384;
                double hi = center + pad;
                low[pos] = center - pad;
                int at = pos;
                int limit = Math.max(start, pos - LOOK_BACK);
                while (at > limit && hi < low[positions[at - 1]]) {
                    positions[at] = positions[at - 1];
                    at--;
                }
                positions[at] = pos;
                if (at != pos) moved++;
            }
        }
        if (Watch.on()) {
            builds++;
            promotions += moved;
            skipped += hidden;
        }
        if (moved + hidden == 0) {
            boolean changed = order != null;
            order = null;
            return changed;
        }
        // Leaving the camera tolerance need not cause another command upload.
        if (!rebuilt && order != null && Arrays.equals(order, 0, size, positions, 0, size)
                && Arrays.equals(outside, 0, size, candidateOutside, 0, size)) return false;
        order = positions;
        positions = committed;
        committed = order;
        boolean[] spare = outside;
        outside = candidateOutside;
        candidateOutside = spare;
        return true;
    }

    String report() {
        return "early depth " + (cached ? "active" : "idle") + ", " + promotions
                + " solid commands advanced, " + skipped + " outside viewport across " + builds + " watched order builds";
    }
}
