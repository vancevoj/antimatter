package rip.antimatter.scale;

import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class StepsTest {
    private static final int W = 1920, H = 1080;

    private static Matrix4f projection(boolean zeroToOne) {
        return new Matrix4f().setPerspective((float) Math.toRadians(70), (float) W / H, .05f, 800, zeroToOne);
    }

    @Test
    void thePlacesSpreadOverThePixelAndHaveItsMiddleAsMean() {
        for (boolean small : new boolean[]{false, true}) {
            Steps s = new Steps();
            int n = small ? Steps.SMALL : Steps.FULL;
            double x = 0, y = 0;
            boolean[] seen = new boolean[16];
            for (int i = 0; i < n; i++) {
                s.next(small);
                assertTrue(Math.abs(s.moveX()) <= .5 && Math.abs(s.moveY()) <= .5);
                x += s.moveX() / n;
                y += s.moveY() / n;
                seen[(int) ((s.moveX() + .5) * 4) + 4 * (int) ((s.moveY() + .5) * 4)] = true;
            }
            assertEquals(0, x, .06);
            assertEquals(0, y, .06);
            int places = 0;
            for (boolean b : seen) if (b) places++;
            assertTrue(places >= 12, places + " of 16 parts of the pixel are looked at");
        }
    }

    /** The world moves by exactly this part of a pixel, whatever the projection is, and its depth stays. */
    @Test
    void theWorldIsMovedByAPartOfAPixel() {
        Steps s = new Steps();
        Random r = new Random(3);
        for (int i = 0; i < 200; i++) {
            s.next(false);
            Matrix4f p = projection(i % 2 == 0).rotateX(r.nextFloat() * .1f).translate(.1f, -.05f, 0), q = new Matrix4f(p);
            s.move(q, W, H);
            Vector4f at = new Vector4f(r.nextFloat() * 20 - 10, r.nextFloat() * 20 - 10, -5 - r.nextFloat() * 300, 1), a = p.transform(new Vector4f(at)), b = q.transform(new Vector4f(at));
            assertEquals(s.moveX(), (b.x / b.w - a.x / a.w) * W / 2, .01);
            assertEquals(s.moveY(), (b.y / b.w - a.y / a.w) * H / 2, .01);
            assertEquals(a.z / a.w, b.z / b.w, 1e-6);
        }
    }

    /** A point of the world, seen in two frames from two places: the way back leads from where it is now to where it was. */
    @Test
    void aPointIsFoundWhereItStoodInTheLastFrame() {
        Random r = new Random(5);
        for (int i = 0; i < 300; i++) {
            boolean zeroToOne = i % 2 == 0;
            Steps s = new Steps();
            Matrix4f p = projection(zeroToOne), first = new Matrix4f().rotateY(r.nextFloat()), second = new Matrix4f(first).rotateY(.01f).rotateX(.01f), back = new Matrix4f();
            double x = 30_000_000 * r.nextDouble(), y = 80, z = -20_000_000 * r.nextDouble(), dx = r.nextDouble() * .4, dy = .1, dz = r.nextDouble() * .4;
            assertFalse(s.frame(p, first, x, y, z, zeroToOne, back), "there is no last frame yet");
            assertTrue(s.frame(p, second, x + dx, y + dy, z + dz, zeroToOne, back));
            // the point, from the eye of the first frame, and from the one of the second
            Vector4f world = second.invert(new Matrix4f()).transform(new Vector4f(r.nextFloat() * 6 - 3, r.nextFloat() * 4 - 2, -8 - r.nextFloat() * 200, 1));
            Vector4f now = new Matrix4f(p).mul(second).transform(new Vector4f(world)), was = new Matrix4f(p).mul(first).transform(new Vector4f(world.x + (float) dx, world.y + (float) dy, world.z + (float) dz, 1));
            Vector4f found = back.transform(new Vector4f(now.x / now.w * .5f + .5f, now.y / now.w * .5f + .5f, zeroToOne ? now.z / now.w : now.z / now.w * .5f + .5f, 1));
            assertEquals(was.x / was.w * .5 + .5, found.x / found.w, .25 / W);
            assertEquals(was.y / was.w * .5 + .5, found.y / found.w, .25 / H);
            assertFalse(s.still());
        }
    }

    @Test
    void standingStillIsNoticedAndAJumpForgetsEverything() {
        Steps s = new Steps();
        Matrix4f p = projection(false), turn = new Matrix4f().rotateY(.3f), back = new Matrix4f();
        s.frame(p, turn, 100, 70, 100, false, back);
        assertTrue(s.frame(p, turn, 100, 70, 100, false, back));
        assertTrue(s.still());
        assertFalse(s.frame(p, turn, 1000, 70, 100, false, back), "another place");
        assertTrue(s.frame(p, turn, 1000, 70, 100, false, back));
        s.forget();
        assertFalse(s.frame(p, turn, 1000, 70, 100, false, back));
    }

    @Test
    void theMeanGoesOverTheSameTimeAtEveryFrameRate() {
        for (int fps : new int[]{45, 60, 120}) {
            double left = Math.pow(1 - Steps.share(1. / fps, false), fps * .13);
            assertEquals(Math.exp(-1), left, .05, fps + " FPS");
        }
        assertTrue(Steps.share(1. / 60, true) < Steps.share(1. / 60, false));
        assertTrue(Steps.share(3, false) <= .2f);
    }
}
