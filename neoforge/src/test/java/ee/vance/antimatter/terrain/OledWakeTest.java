package ee.vance.antimatter.terrain;

import net.minecraft.client.CameraType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The predicted view must contain the real view: every section box vanilla's frustum accepts (at the same pose, and at
 * the poses the camera reaches within the horizon while turning at a steady rate) must pass the wake test.
 */
class OledWakeTest {
    private static Frustum vanilla(double x, double y, double z, float yaw, float pitch, double fovY, double aspect) {
        Quaternionf rot = new Quaternionf().rotationYXZ((float) Math.PI - yaw * (float) (Math.PI / 180.0), -pitch * (float) (Math.PI / 180.0), 0);
        Matrix4f view = new Matrix4f().rotation(rot.conjugate(new Quaternionf()));
        Matrix4f proj = new Matrix4f().perspective((float) Math.toRadians(fovY), (float) aspect, 0.05f, 1024f);
        Frustum f = new Frustum(view, proj);
        f.prepare(x, y, z);
        return f;
    }

    private static AABB section(int sx, int sy, int sz) {
        return new AABB(sx * 16, sy * 16, sz * 16, sx * 16 + 16, sy * 16 + 16, sz * 16 + 16);
    }

    @Test
    void stillCameraContainsTheView() {
        Random r = new Random(1);
        Oled.WakeTest w = new Oled.WakeTest();
        int checked = 0;
        int rejected = 0;
        for (int round = 0; round < 200; round++) {
            double x = r.nextDouble() * 1000 - 500;
            double y = r.nextDouble() * 200 - 50;
            double z = r.nextDouble() * 1000 - 500;
            float yaw = r.nextFloat() * 360 - 180;
            float pitch = r.nextFloat() * 180 - 90;
            double fov = 30 + r.nextDouble() * 80;
            double aspect = 0.5 + r.nextDouble() * 2.5;
            CameraType type = CameraType.values()[r.nextInt(3)];
            Oled.testCamera(x, y, z, yaw, pitch, fov, aspect, 0, 0, type);
            w.setup(false, 70);
            Frustum f = vanilla(x, y, z, yaw, pitch, fov, aspect);
            int cx = (int) Math.floor(x / 16);
            int cy = (int) Math.floor(y / 16);
            int cz = (int) Math.floor(z / 16);
            for (int dx = -8; dx <= 8; dx++) {
                for (int dy = -6; dy <= 6; dy++) {
                    for (int dz = -8; dz <= 8; dz++) {
                        AABB b = section(cx + dx, cy + dy, cz + dz);
                        boolean in = f.isVisible(b);
                        boolean wake = w.isVisible(b);
                        if (in) {
                            checked++;
                            assertTrue(wake, "section in view but not awake: round " + round);
                        } else if (!wake) {
                            rejected++;
                        }
                    }
                }
            }
        }
        assertTrue(checked > 10000, "too few sections in view: " + checked);
        // the wake set must still leave a good part of the world asleep (not just "everything")
        assertTrue(rejected > 0, "wake test accepted everything");
    }

    @Test
    void turningCameraContainsTheViewsAhead() {
        Random r = new Random(2);
        Oled.WakeTest w = new Oled.WakeTest();
        double t = Oled.horizon();
        for (int round = 0; round < 100; round++) {
            double x = r.nextDouble() * 1000 - 500;
            double y = 70;
            double z = r.nextDouble() * 1000 - 500;
            float yaw = r.nextFloat() * 360 - 180;
            float pitch = r.nextFloat() * 120 - 60;
            double rate = (r.nextBoolean() ? 1 : -1) * (30 + r.nextDouble() * 300);
            Oled.testCamera(x, y, z, yaw, pitch, 70, 16 / 9.0, rate, 0, CameraType.FIRST_PERSON);
            w.setup(false, 70);
            if (w.all) {
                continue;
            }
            for (int k = 0; k <= 8; k++) {
                float yk = (float) (yaw + rate * t * k / 8);
                Frustum f = vanilla(x, y, z, yk, pitch, 70, 16 / 9.0);
                int cx = (int) Math.floor(x / 16);
                int cz = (int) Math.floor(z / 16);
                for (int dx = -8; dx <= 8; dx++) {
                    for (int dy = 0; dy <= 8; dy++) {
                        for (int dz = -8; dz <= 8; dz++) {
                            AABB b = section(cx + dx, dy, cz + dz);
                            if (f.isVisible(b)) {
                                assertTrue(w.isVisible(b), "section ahead of the turn not awake: round " + round + " step " + k);
                            }
                        }
                    }
                }
            }
        }
    }

    /** Cost of the wake test per section box (the scan asks it about every node of the graph). */
    @Test
    void costPerSection() {
        Oled.WakeTest w = new Oled.WakeTest();
        Oled.testCamera(5, 70, 5, 30, 10, 70, 16 / 9.0, 90, 0, CameraType.FIRST_PERSON);
        w.setup(false, 70);
        AABB[] boxes = new AABB[100_000];
        Random r = new Random(3);
        for (int i = 0; i < boxes.length; i++) {
            boxes[i] = section(r.nextInt(64) - 32, r.nextInt(24) - 4, r.nextInt(64) - 32);
        }
        int in = 0;
        long best = Long.MAX_VALUE;
        for (int round = 0; round < 20; round++) {
            long t0 = System.nanoTime();
            in = 0;
            for (AABB b : boxes) {
                if (w.isVisible(b)) {
                    in++;
                }
            }
            best = Math.min(best, System.nanoTime() - t0);
        }
        System.out.printf("OLED wake test: %d cones, %.1f ns per section box, %d of %d awake (RD 32 sized grid)%n",
                w.cones, best / (double) boxes.length, in, boxes.length);
        assertTrue(in > 0 && in < boxes.length);
    }

    @Test
    void fastSpinWakesEverything() {
        Oled.WakeTest w = new Oled.WakeTest();
        Oled.testCamera(0, 70, 0, 0, 0, 70, 16 / 9.0, 2000, 0, CameraType.FIRST_PERSON);
        w.setup(false, 70);
        assertTrue(w.all);
        assertEquals(0, w.cones);
    }
}
