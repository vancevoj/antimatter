package rip.antimatter.land;

import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** With a zoom or a spyglass the land one looks at has single blocks, and nothing else changes. */
class LandScopeTest {
    private static final int LINES = 1080;
    private static final double USUAL = LINES / 2. / Math.tan(Math.toRadians(35));

    /** Looks along x, a little down. */
    private static LandScope scope(double zoom, int most) {
        double fov = 2 * Math.atan(Math.tan(Math.toRadians(35)) / zoom);
        Matrix4f view = new Matrix4f().perspective((float) fov, 16 / 9f, .05f, 1e5f).lookAlong(1, -.03f, 0, 0, 1, 0);
        return new LandScope(view, USUAL * zoom, most);
    }

    private static LandView.Eye eye(LandScope s) {
        return new LandView.Eye(0, 120, 0, 1, 0, USUAL / 8, 4096, 200, 1, s);
    }

    /** Everything is made that is asked for, until nothing is missing. */
    private static LandView.Choice whole(LandView.Eye eye, Set<Long> there, Set<Long> hidden) {
        LandView.Pieces p = new LandView.Pieces() {
            @Override
            public boolean ready(long key) {
                return there.contains(key);
            }

            @Override
            public double low(long key) {
                return 40;
            }

            @Override
            public double high(long key) {
                return 90;
            }

            @Override
            public boolean hidden(long key) {
                return hidden.contains(key);
            }
        };
        LandView.Choice c;
        for (int i = 0; (c = LandView.choose(eye, p)).missing().length > 0; i++) {
            assertTrue(i < 60, "it never ends");
            for (long key : c.missing()) there.add(key);
        }
        return c;
    }

    private static int level(LandView.Choice c, double x, double z) {
        for (long key : c.draw()) {
            int w = LandKey.width(LandKey.level(key));
            if (Math.floorDiv((int) x, w) == LandKey.x(key) && Math.floorDiv((int) z, w) == LandKey.z(key)) return LandKey.level(key);
        }
        return -1;
    }

    @Test
    void onlyWhatIsLookedAtGetsFiner() {
        Set<Long> there = new HashSet<>();
        LandView.Choice before = whole(eye(null), there, Set.of()), close = whole(eye(scope(10, 1 << 14)), there, Set.of());
        for (int x = 400; x < 4000; x += 300) {
            assertEquals(0, level(close, x, 3), "single blocks at " + x);
            assertTrue(level(before, x, 3) > 0, "coarse without it at " + x);
            assertEquals(level(before, -x, 3), level(close, -x, 3), "behind the eye at " + x);
            assertEquals(level(before, 3, x), level(close, 3, x), "beside it at " + x);
        }
        assertArrayEquals(before.draw(), whole(eye(null), there, Set.of()).draw(), "and afterwards all is as it was");
    }

    @Test
    void asFineAsThePictureNeeds() {
        LandView.Choice c = whole(eye(scope(2, 1 << 14)), new HashSet<>(), Set.of());
        // Twice as close a block is a pixel wide at about 1540 blocks.
        assertEquals(0, level(c, 1900, 3));
        assertEquals(1, level(c, 2600, 3));
    }

    @Test
    void neverTooMany() {
        Set<Long> there = new HashSet<>();
        int before = whole(eye(null), there, Set.of()).wanted(), most = 600;
        LandScope s = scope(10, most);
        LandView.Choice c = whole(eye(s), there, Set.of());
        assertTrue(c.wanted() - before <= most + 8, c.wanted() - before + " more");
        assertTrue(s.columns > LandScope.SHARP);
        assertEquals(0, level(c, 500, 3), "what is near stays sharp longest");
    }

    @Test
    void nothingIsMadeBehindAMountain() {
        Set<Long> there = new HashSet<>();
        whole(eye(null), there, Set.of());
        Set<Long> hidden = new HashSet<>(there);
        int before = there.size();
        whole(eye(scope(10, 1 << 14)), there, hidden);
        assertEquals(before, there.size());
    }

    @Test
    void whatCountsAsClose() {
        double at70 = 1 / Math.tan(Math.toRadians(35));
        assertEquals(at70, LandScope.usual(at70, 70), 1e-9);
        double running = 1 / Math.tan(Math.toRadians(40)), bow = 1 / Math.tan(Math.toRadians(70 * .85 / 2));
        assertEquals(running, LandScope.usual(running, 70), 1e-9);
        assertEquals(bow, LandScope.usual(bow, 70), 1e-9, "a bow does not count");
        assertEquals(at70, LandScope.usual(at70 * 4, 70), 1e-9, "the zoom");
        assertEquals(at70, LandScope.usual(1 / Math.tan(Math.toRadians(3.5)), 70), 1e-9, "a spyglass");
        double at30 = 1 / Math.tan(Math.toRadians(15));
        assertTrue(LandScope.usual(at30, 30) < at30 / LandScope.CLOSER, "a narrow field of view in the settings");
    }

    @Test
    void aSmallTurnIsTheSame() {
        LandScope s = scope(4, 100);
        assertTrue(scope(4, 100).still(s));
        assertFalse(scope(5, 100).still(s));
        Matrix4f aside = new Matrix4f().perspective((float) (2 * Math.atan(Math.tan(Math.toRadians(35)) / 4)), 16 / 9f, .05f, 1e5f).lookAlong(1, -.03f, .2f, 0, 1, 0);
        assertFalse(new LandScope(aside, USUAL * 4, 100).still(s));
        assertEquals(1, s.middle(1000, -30, 0), .01);
        assertTrue(s.middle(1000, -30, 300) < .5);
    }
}
