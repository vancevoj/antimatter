package ee.vance.antimatter.terrain;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;
import java.util.Random;
import static org.junit.jupiter.api.Assertions.*;

class DistantSurfaceTest {
    @Test
    void movingViewsMustHaveRoomForRepeatedUses() {
        assertTrue(DistantSurface.movingRoom(1_500_000, .2, .72));
        assertTrue(!DistantSurface.movingRoom(1_700_000, .2, .72));
        assertTrue(!DistantSurface.movingRoom(1_000_000, .3, .72));
        assertTrue(!DistantSurface.movingRoom(1_000_000, 0, .72));
        assertTrue(!DistantSurface.movingRoom(1_000_000, Double.NaN, .72));
    }

    @Test
    void stationaryViewsRequireExactPositionAndTimeForReuse() {
        assertTrue(DistantSurface.fixedView(false, 16_666_667L, 0, 0, 0));
        assertTrue(!DistantSurface.fixedView(true, 500_000L, 0, 0, 0));
        assertTrue(!DistantSurface.fixedView(false, 0, 0, 0, 0));
        assertTrue(!DistantSurface.fixedView(false, 18_000_001L, 0, 0, 0));
        assertTrue(!DistantSurface.fixedView(false, 8_000_000L, 1e-12, 0, 0));
        assertTrue(!DistantSurface.fixedView(false, 8_000_000L, 0, -1e-12, 0));
        assertTrue(!DistantSurface.fixedView(false, 8_000_000L, 0, 0, Double.NaN));
        assertTrue(DistantSurface.captureInTick(8_000_000L, .5f));
        assertTrue(!DistantSurface.captureInTick(8_000_000L, .9f));
        assertTrue(!DistantSurface.captureInTick(16_666_667L, .5f));
        assertTrue(!DistantSurface.captureInTick(200_000L, Float.NaN));
    }

    @Test
    void nearAndSmallViewsKeepTheOriginalLimit() {
        for (double base : new double[]{.72, .98}) {
            assertTrue(DistantSurface.distanceLimit(base, 24, 2160) == base);
            assertTrue(DistantSurface.distanceLimit(base, 120, 480) == base);
            assertTrue(DistantSurface.distanceLimit(base, Double.NaN, 1080) == base);
            double last = base;
            for (int depth = 12; depth <= 100; depth++) {
                double limit = DistantSurface.distanceLimit(base, depth, 900);
                assertTrue(limit >= last && limit <= 900 / 680.0);
                last = limit;
            }
            assertTrue(last > base);
            assertTrue(DistantSurface.distanceLimit(base, 64, 2160) <= 1.45);
        }
    }

    @Test
    void motionBoundIncludesEdgeAndForwardMotion() {
        var random = new Random(296);
        var m = new Matrix4f().perspective(1.2f, 16f / 9f, 0.05f, 500f);
        for (int i = 0; i < 12000; i++) {
            double w = random.nextDouble(14, 200);
            double x = random.nextDouble(-1, 1), y = random.nextDouble(-1, 1);
            double dx = random.nextDouble(-0.1, 0.1), dy = random.nextDouble(-0.1, 0.1), dz = random.nextDouble(-0.1, 0.1);
            double limit = DistantSurface.shift(m, dx, dy, dz, w, 1600, 900);
            assertTrue(800 * Math.abs((x * w + m.m00() * dx) / (w - dz) - x) <= limit);
            assertTrue(450 * Math.abs((y * w + m.m11() * dy) / (w - dz) - y) <= limit);
        }
    }

    @Test
    void clippingOrNonfiniteMotionNeverQualifies() {
        var m = new Matrix4f().perspective(1.2f, 16f / 9f, .05f, 500);
        assertTrue(Double.isInfinite(DistantSurface.shift(m, 0, 0, 22, 22, 1600, 900)));
        assertTrue(Double.isInfinite(DistantSurface.shift(m, 0, 0, Double.NaN, 22, 1600, 900)));
        assertTrue(DistantSurface.shift(m, 1, 0, 0, 60, 1600, 900) > .5);
    }

    @Test
    void arbitraryVisibleCornersAreNeverCloserThanConeBound() {
        var random = new Random(88252);
        var bound = new DistantSurface.Cone();
        assertTrue(!bound.set(new Matrix4f().zero()));
        for (int i = 0; i < 250; i++) {
            var m = new Matrix4f().perspective(random.nextFloat(.5f,2.2f), random.nextFloat(.65f,3f), .05f,1024);
            m.m20(random.nextFloat(-.1f,.1f)).m21(random.nextFloat(-.1f,.1f));
            m.translate(.3f,-.2f,.4f).rotateXYZ(random.nextFloat()*6,random.nextFloat()*6,random.nextFloat()*6);
            assertTrue(bound.set(m));
            var inv = new org.joml.Matrix3d(m.m00(),m.m01(),m.m03(),m.m10(),m.m11(),m.m13(),
                    m.m20(),m.m21(),m.m23()).invert();
            for (int k = 0; k < 120; k++) {
                double w = random.nextDouble(.1, 1024);
                double x = k < 4 ? ((k&1)==0 ? 1 : -1) : random.nextDouble(-1,1);
                double y = k < 4 ? (k<2 ? 1 : -1) : random.nextDouble(-1,1);
                var r = new org.joml.Vector3d(w*x-m.m30(),w*y-m.m31(),w-m.m33()).mul(inv);
                double hx = random.nextDouble(0,8), hy = random.nextDouble(0,8), hz = random.nextDouble(0,8);
                double test = bound.lower(r.x+hx+1, r.y-hy-1, r.z+hz+1, hx,hy,hz);
                assertTrue(test <= w);
                assertTrue(bound.lower(r.x-hx-1,r.y+hy+1,r.z-hz-1,hx,hy,hz) <= w);
            }
        }
    }

    @Test
    void fogDriftIsMeasuredFromTheCapture() {
        float[] start = {.5f, .25f, .75f, 1f};
        float[] next = start.clone();
        next[2] += 1f / 2048;
        assertTrue(DistantSurface.sameFog(start, next));
        next[2] += 1f / 2048;
        assertTrue(!DistantSurface.sameFog(start, next));
        next[2] = Float.NaN;
        assertTrue(!DistantSurface.sameFog(start, next));
        next[2] = start[2];
        next[3] = .99999f;
        assertTrue(!DistantSurface.sameFog(start, next));
    }

    @Test
    void combinedCaptureIsTheOpaqueOneOnlyWhenNothingDrewAfterIt() {
        assertTrue(DistantSurface.sameAsOpaque(true, 0, 0, false));
        // water or glass on screen: its colour and depth are only in main
        assertFalse(DistantSurface.sameAsOpaque(false, 0, 0, false));
        // an animal group drew between the opaque copy and the translucent layer
        assertFalse(DistantSurface.sameAsOpaque(true, 1, 0, false));
        assertFalse(DistantSurface.sameAsOpaque(true, 0, 2, false));
        assertFalse(DistantSurface.sameAsOpaque(true, 0, 0, true));
    }
}
