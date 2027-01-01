package ee.vance.antimatter.bench;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CausesTest {
    private static final long MS = 1_000_000;

    @Test
    void theCardIsTheLimitWhenItWorksThroughTheFrame() {
        Causes c = new Causes();
        for (int i = 0; i < 400; i++) {
            c.frame(i, 4 * MS, MS, false, 0);
            if (i >= 3) c.graphics(i - 3, i % 4 == 0 ? 3_900_000 : 2 * MS);   // the results come three frames late
        }
        var v = c.values();
        assertEquals(1.0, v.get("threadMs"));
        assertEquals(.25, (double) v.get("graphicsBound"), .01);
        assertEquals(2.475, (double) v.get("graphicsMs"), .01);
        assertEquals(0, v.get("longFrames"));
    }

    @Test
    void everyLongFrameHasOneCause() {
        Causes c = new Causes();
        for (int i = 0; i < 1000; i++) {
            boolean slow = i > 100 && i % 100 == 0;
            int kind = i / 100 % 4;
            c.frame(i, slow ? 20 * MS : 4 * MS, slow && kind == 1 ? 18 * MS : MS, slow && kind == 2, i == 400 ? 15 * MS : 0);
            if (i >= 2) c.graphics(i - 2, (i - 2) > 100 && (i - 2) % 100 == 0 && (i - 2) / 100 % 4 == 3 ? 19 * MS : MS);
        }
        var v = c.values();
        assertEquals(8, v.get("longFrames"));
        assertEquals(2, v.get("longCollector"), "200 and 600");
        assertEquals(2, v.get("longGraphics"), "300 and 700");
        assertEquals(2, v.get("longThread"), "500 and 900");
        assertEquals(2, v.get("longWaiting"), "400 and 800");
        assertEquals(1, v.get("longAtScreen"), "400");
    }

    @Test
    void withoutAnyNumbersNothingIsMadeUp() {
        Causes c = new Causes();
        c.graphics(5, MS);
        for (int i = 0; i < 50; i++) c.frame(i, MS, -1, false, 0);
        var v = c.values();
        assertFalse(v.containsKey("threadMs") || v.containsKey("graphicsMs") || v.containsKey("graphicsBound"));
    }
}
