package ee.vance.antimatter.terrain;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import org.joml.Matrix4f;

/**
 * Conservative screen rectangle (NDC) of one section layer's exact geometry box, for ordering blended draws: two draws
 * whose rectangles do not overlap cannot touch the same pixel. Any corner near or behind the eye gives "whole screen".
 * A margin of 4 pixels covers rasterization rules and float rounding.
 */
final class ScreenRect {
    private static final Matrix4f M = new Matrix4f();
    private static final float[] OUT = new float[4];
    private static double cx;
    private static double cy;
    private static double cz;
    private static float mx;
    private static float my;

    private ScreenRect() {
    }

    private static final Matrix4f LAST = new Matrix4f();
    /** Changes whenever the projection, the view, the camera or the margins change: cached rectangles hold while equal. */
    private static int view = 1;

    /** The view the rectangles are computed for: equal values mean equal rectangles for equal inputs. */
    static int view() {
        return view;
    }

    /** Current projection times view. Valid until the next setup. */
    static org.joml.Matrix4fc matrix() {
        return M;
    }

    static void setup(Matrix4f proj, Matrix4f view, double camX, double camY, double camZ) {
        LAST.set(M);
        double ox = cx, oy = cy, oz = cz;
        float omx = mx, omy = my;
        M.set(proj).mul(view);
        cx = camX;
        cy = camY;
        cz = camZ;
        var t = Minecraft.getInstance().getMainRenderTarget();
        mx = 8f / Math.max(1, t.width);
        my = 8f / Math.max(1, t.height);
        if (!M.equals(LAST) || cx != ox || cy != oy || cz != oz || mx != omx || my != omy) {
            ScreenRect.view++;
        }
    }

    /** The rectangle (shared array, consume at once) or null for the whole screen. */
    static float[] of(SectionData d, int l, BlockPos o) {
        float[] b = d.bounds[l];
        if (b == null) {
            return null;
        }
        // A pure function of (projection x view, camera, margins, origin, bounds): kept on the section while all hold,
        // so a still camera projects no corners. The bounds array is replaced (never changed) on a new mesh.
        long packed = o.asLong();
        if (d.rectView[l] == view && d.rectBounds[l] == b && d.rectOrigin[l] == packed) {
            return d.rectNull[l] ? null : d.rect[l];
        }
        float[] r = compute(b, o);
        d.rectView[l] = view;
        d.rectBounds[l] = b;
        d.rectOrigin[l] = packed;
        d.rectNull[l] = r == null;
        if (r != null) {
            float[] keep = d.rect[l];
            if (keep == null) {
                keep = d.rect[l] = new float[4];
            }
            System.arraycopy(r, 0, keep, 0, 4);
            return keep;
        }
        return null;
    }

    private static float[] compute(float[] b, BlockPos o) {
        float x0 = Float.POSITIVE_INFINITY, y0 = x0, x1 = Float.NEGATIVE_INFINITY, y1 = x1;
        for (int c = 0; c < 8; c++) {
            float x = (float) (o.getX() - cx + ((c & 1) != 0 ? b[3] : b[0]));
            float y = (float) (o.getY() - cy + ((c & 2) != 0 ? b[4] : b[1]));
            float z = (float) (o.getZ() - cz + ((c & 4) != 0 ? b[5] : b[2]));
            float w = M.m03() * x + M.m13() * y + M.m23() * z + M.m33();
            if (!(w > 0.05f)) {
                return null;
            }
            float px = (M.m00() * x + M.m10() * y + M.m20() * z + M.m30()) / w;
            float py = (M.m01() * x + M.m11() * y + M.m21() * z + M.m31()) / w;
            if (!Float.isFinite(px) || !Float.isFinite(py)) {
                return null;
            }
            x0 = Math.min(x0, px);
            x1 = Math.max(x1, px);
            y0 = Math.min(y0, py);
            y1 = Math.max(y1, py);
        }
        OUT[0] = x0 - mx;
        OUT[1] = y0 - my;
        OUT[2] = x1 + mx;
        OUT[3] = y1 + my;
        return OUT;
    }
}
