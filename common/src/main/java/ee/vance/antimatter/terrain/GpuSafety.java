package ee.vance.antimatter.terrain;

import ee.vance.antimatter.core.Log;
import org.lwjgl.system.MemoryUtil;

import java.util.Locale;

/**
 * Every terrain draw stays inside its buffers, provably, before the GPU sees it. Intel's i915 hung on something the
 * store submitted (GPU HANG and context resets on a Meteor Lake iGPU) while NVIDIA and llvmpipe let it pass;
 * what the GPU cannot be trusted to bound is bounded here:
 * <ul>
 *   <li>indirect commands: read only inside the command buffer, instance count 0 or 1, index range inside the bound
 *       index buffer, base vertex inside the vertex buffer, and on the shared quad pattern every vertex the range
 *       reaches inside it too (checked when the command template is uploaded and whenever any arena changed size);</li>
 *   <li>CPU multi-draw entries: the same range rules, per entry, before the call;</li>
 *   <li>the occlusion test's shader: every storage index bounds-checked, every loop capped (see Occlusion).</li>
 * </ul>
 * A command or entry that breaks a rule draws nothing (count 0), is counted, and the first few are logged with their
 * numbers: in the normal case nothing is changed and nothing is logged.
 */
final class GpuSafety {
    static long badCommands;
    static long badEntries;
    static long badReads;
    private static int logged;

    private GpuSafety() {
    }

    /** Indices in the element buffer a page batch of this kind binds. */
    static long indexCap(Pages.Page pg, boolean indexed) {
        if (indexed) {
            return pg.indices == null ? 0 : pg.indices.capUnits;
        }
        return Terrain.QuadIndex.quads() * 6L;
    }

    /**
     * One draw: {@code count} indices from {@code first} with {@code base} added. False if any index or vertex it can
     * reach lies outside the bound buffers.
     */
    static boolean inRange(long count, long first, long base, Pages.Page pg, boolean indexed, long idxCap) {
        long vtxCap = pg.vertices.capUnits;
        if (count < 0 || first < 0 || first + count > idxCap || base < 0 || base > vtxCap) {
            return false;
        }
        if (count == 0) {
            return true;
        }
        // the shared quad pattern (and a page's sequential prefix) reaches vertices 4q .. 4q+3 of quad q
        if (!indexed || first + count <= pg.prefixQuads * 6L) {
            long quadsEnd = (first + count + 5) / 6;
            return base + quadsEnd * 4 <= vtxCap;
        }
        return true; // a page's own index lists: the GPU bounds-checks vertex fetches against the vertex buffer
    }

    /**
     * Indirect commands {@code [from, from + n)} of {@code cmds} for one batch: out-of-range ones are set to draw nothing.
     * Returns how many were fixed.
     */
    static int commands(long cmds, int from, int n, int cmdCount, Pages.Page pg, boolean indexed, int instances, String where) {
        long idxCap = indexCap(pg, indexed);
        int bad = 0;
        int end = Math.min(from + n, cmdCount);
        for (int c = Math.max(0, from); c < end; c++) {
            long p = cmds + 20L * c;
            int count = MemoryUtil.memGetInt(p);
            int inst = MemoryUtil.memGetInt(p + 4);
            int first = MemoryUtil.memGetInt(p + 8);
            int base = MemoryUtil.memGetInt(p + 12);
            int bi = MemoryUtil.memGetInt(p + 16);
            if (inst >= 0 && inst <= 1 && bi >= 0 && bi <= Math.max(0, instances) && inRange(count, first, base, pg, indexed, idxCap)) {
                continue;
            }
            bad++;
            report(String.format(Locale.ROOT, "%s command %d: count %d, instances %d, first index %d, base vertex %d, base instance %d; "
                            + "buffers hold %d indices (%s), %d vertices, %d sections", where, c, count, inst, first, base, bi, idxCap,
                    indexed ? "page list" : "quad pattern", pg.vertices.capUnits, instances));
            MemoryUtil.memPutInt(p, 0);
            MemoryUtil.memPutInt(p + 4, 0);
            MemoryUtil.memPutInt(p + 8, 0);
            MemoryUtil.memPutInt(p + 12, 0);
            MemoryUtil.memPutInt(p + 16, 0);
        }
        badCommands += bad;
        return bad;
    }

    /** CPU multi-draw entries {@code [start, start + n)} of {@code dr} for one batch: out-of-range ones draw nothing. */
    static void entries(Terrain.Draws dr, int start, int n, Pages.Page pg, boolean indexed, String where) {
        long idxCap = indexCap(pg, indexed);
        for (int i = start; i < start + n; i++) {
            int count = dr.count(i);
            long off = dr.offset(i);
            int base = dr.base(i);
            if ((off & 3) == 0 && inRange(count, off >> 2, base, pg, indexed, idxCap)) {
                continue;
            }
            badEntries++;
            report(String.format(Locale.ROOT, "%s entry %d: count %d, byte offset %d, base vertex %d; buffers hold %d indices (%s), %d vertices",
                    where, i, count, off, base, idxCap, indexed ? "page list" : "quad pattern", pg.vertices.capUnits));
            dr.setCount(i, 0);
        }
    }

    static void report(String what) {
        if (logged < 5) {
            logged++;
            Log.warn("Terrain GPU safety: " + what + " (out of range: it draws nothing)" + (logged == 5 ? "; further ones are only counted" : ""));
        }
    }

    static String line() {
        return "GPU safety: " + badCommands + " indirect commands and " + badEntries + " draw entries out of range (drawn as nothing), "
                + badReads + " command reads past the buffer skipped";
    }
}
