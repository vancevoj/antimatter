package rip.antimatter.land;

import java.nio.FloatBuffer;

/** The far pass has its own depth projection. Only the four side planes are shared
 * with Minecraft. Test the entire tile, including submerged faces and skirts. */
final class LandClip {
    private final double[] planes = new double[16];

    void set(FloatBuffer model, FloatBuffer projection) {
        for (int side = 0; side < 4; side++) {
            int row = side >> 1, sign = (side & 1) == 0 ? 1 : -1;
            for (int c = 0; c < 4; c++) {
                double sum = 0;
                for (int j = 0; j < 4; j++)
                    sum += (projection.get(4 * j + 3) + sign * projection.get(4 * j + row)) * model.get(4 * c + j);
                planes[4 * side + c] = sum;
            }
        }
    }

    boolean visible(double x, double z, int width, double bottom, double top) {
        for (int i = 0; i < 16; i += 4) {
            double a = planes[i], b = planes[i + 1], c = planes[i + 2];
            // Expand by one block to cover the rounding in the float uniforms.
            if (a * (a < 0 ? x - 1 : x + width + 1)
                    + b * (b < 0 ? bottom - 1 : top + 1)
                    + c * (c < 0 ? z - 1 : z + width + 1) + planes[i + 3] < 0) return false;
        }
        return true;
    }
}
