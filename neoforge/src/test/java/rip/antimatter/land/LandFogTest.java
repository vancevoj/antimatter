package rip.antimatter.land;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LandFogTest {
    @Test
    void aHundredIsAsItAlwaysWas() {
        for (float usual : new float[]{.45f, .6f}) assertEquals(usual, LandWish.fogStart(usual, 100), 1e-6);
        assertEquals(.96f, LandWish.fogEnd(100));
        assertEquals(1, LandWish.clearer(100));
    }

    @Test
    void moreIsNeverClearer() {
        for (float usual : new float[]{.45f, .6f}) for (int i = 1; i < LandWish.FOGS.size(); i++) {
            int less = LandWish.FOGS.get(i - 1), more = LandWish.FOGS.get(i);
            assertTrue(LandWish.fogStart(usual, more) < LandWish.fogStart(usual, less), "begins nearer at " + more);
            assertTrue(LandWish.fogEnd(more) <= LandWish.fogEnd(less));
            assertTrue(LandWish.clearer(more) < LandWish.clearer(less));
        }
        for (int p : LandWish.FOGS) {
            assertTrue(LandWish.fogStart(.6f, p) < LandWish.fogEnd(p), "it has to begin before it ends, at " + p);
            assertTrue(LandWish.fogStart(.45f, p) > 0);
            assertEquals(p, LandWish.FOGS.get(LandWish.fog(p)));
        }
        assertTrue(LandWish.fogStart(.45f, 0) > .9f, "a clear view, only the rim is hidden");
    }

    @Test
    void anyNumberInTheFileFindsItsPlace() {
        assertEquals(4, LandWish.fog(104));
        assertEquals(0, LandWish.fog(-20));
        assertEquals(8, LandWish.fog(9999));
    }
}
