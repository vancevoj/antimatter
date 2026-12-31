package ee.vance.antimatter.scale;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpanSamplingTest {
    private static int timed(boolean armed, int frames) {
        int n = 0;
        for (long i = 0; i < frames; i++) {
            if (SpanSampling.due(i, armed)) n++;
        }
        return n;
    }

    @Test
    void noTimersUntilAskedFor() {
        assertEquals(0, timed(false, 1000));
    }

    @Test
    void armedTimesOneFrameInThirty() {
        assertEquals(1000 / SpanSampling.ARMED_EVERY + 1, timed(true, 1000));
        assertTrue(SpanSampling.due(0, true));
        assertFalse(SpanSampling.due(1, true));
    }
}
