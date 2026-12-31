package ee.vance.antimatter.fg;

import org.joml.Matrix4f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.Random;

/**
 * Once per session, on this driver, before frame generation shows anything: a known frame (random colours, a plane
 * of constant depth) reprojected to its own camera must come back bit for bit through every available path (GL 3.3
 * fragment, GL 4.3 compute) and the combine pass, with no GL error. Uses slot 0 before any real frame is kept.
 */
final class FgSelfTest {
    private FgSelfTest() {
    }

    static String run() {
        int w = FgGl.width;
        int h = FgGl.height;
        if (w < 8 || h < 8) {
            return "no targets";
        }
        FgGl.glErrors();
        ByteBuffer pattern = MemoryUtil.memAlloc(w * h * 4);
        ByteBuffer out = MemoryUtil.memAlloc(w * h * 4);
        int[] target = FgGl.testTarget();
        try {
            Random r = new Random(11);
            for (int i = 0; i < w * h; i++) {
                pattern.put(i * 4, (byte) r.nextInt(256));
                pattern.put(i * 4 + 1, (byte) r.nextInt(256));
                pattern.put(i * 4 + 2, (byte) r.nextInt(256));
                pattern.put(i * 4 + 3, (byte) 255);
            }
            FgGl.testFill(0, pattern, 0.6f);
            FgMath.Cam cam = new FgMath.Cam();
            cam.x = 1234.5;
            cam.y = 70;
            cam.z = -987.25;
            cam.yaw = 37;
            cam.pitch = 12;
            cam.projection.set(new Matrix4f().perspective((float) Math.toRadians(70), w / (float) h, 0.05f, 512f));
            Matrix4f m = cam.viewProjection(new Matrix4f());
            Matrix4f inv = new Matrix4f(m).invert();
            for (int path = 0; path < (FgGl.compute ? 2 : 1); path++) {
                FgGl.reproject(0, 0, inv, m, new float[]{0, 0, 0, 0}, path == 1);
                FgGl.combine(target[0], 1f, -1f, 0, false, new float[3], 0, false);
                FgGl.read(target[0], out);
                int diffs = 0;
                for (int i = 0; i < w * h * 4; i++) {
                    if ((i & 3) != 3 && out.get(i) != pattern.get(i)) {
                        diffs++;
                    }
                }
                if (diffs > 0) {
                    return diffs + " colour values changed by an identity reprojection (" + (path == 1 ? "compute" : "fragment") + " path)";
                }
            }
            int err = FgGl.glErrors();
            if (err > 0) {
                return err + " GL errors";
            }
            return null;
        } finally {
            FgGl.freeTarget(target);
            MemoryUtil.memFree(pattern);
            MemoryUtil.memFree(out);
        }
    }
}
