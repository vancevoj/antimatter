package ee.vance.antimatter.oled;

import org.joml.Matrix4fc;
import java.nio.ByteBuffer;

final class SkyQuad {
    private SkyQuad() {}

    // The entire convex hull must miss a single clip plane. No division by
    // W, so a quad crossing the eye or covering the screen stays visible.
    static boolean outside(Matrix4fc m, ByteBuffer points, int stride) {
        if (stride < 12 || points.remaining() / stride != 4) return false;
        int common = 15;
        for (int i = 0, p = points.position(); i < 4; i++, p += stride) {
            float x = points.getFloat(p), y = points.getFloat(p + 4), z = points.getFloat(p + 8);
            float cx = m.m00()*x + m.m10()*y + m.m20()*z + m.m30();
            float cy = m.m01()*x + m.m11()*y + m.m21()*z + m.m31();
            float w  = m.m03()*x + m.m13()*y + m.m23()*z + m.m33();
            if (!Float.isFinite(cx) || !Float.isFinite(cy) || !Float.isFinite(w)) return false;
            // Leave a wide margin for float rounding near the edge.
            float edge = w + .01f * (1 + Math.abs(w));
            common &= (cx > edge ? 1 : 0) | (-cx > edge ? 2 : 0)
                    | (cy > edge ? 4 : 0) | (-cy > edge ? 8 : 0);
            if (common == 0) return false;
        }
        return true;
    }
}
