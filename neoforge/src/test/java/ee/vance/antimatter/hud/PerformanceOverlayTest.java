package ee.vance.antimatter.hud;

import ee.vance.antimatter.core.Config;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PerformanceOverlayTest {
    @Test
    void legacyPositionValuesStillEnableTheCounter() {
        assertEquals(FpsOverlay.Mode.FPS, FpsOverlay.Mode.of("right"));
        assertEquals(FpsOverlay.Mode.FPS, FpsOverlay.Mode.of("left"));
        assertEquals(FpsOverlay.Mode.PERFORMANCE, FpsOverlay.Mode.of("performance"));
        assertEquals(FpsOverlay.Mode.OFF, FpsOverlay.Mode.of("unknown"));
    }

    @Test
    void disabledAndInvalidModesBypassCounterAndDrawing() {
        String saved = Config.hudFps;
        try {
            for (String mode : new String[]{"off", "invalid"}) {
                Config.hudFps = mode;
                FpsOverlay.onFrame(500_000_000L);
                FpsOverlay.onExtraFrame();
                FpsOverlay.onFrame(510_000_000L);
                assertEquals(0, FpsOverlay.realFps());
                FpsOverlay.render(null, null);
            }
        } finally {
            Config.hudFps = saved;
        }
    }

    @Test
    void workerWaitDoesNotShortenTheNextSamplingWindow() {
        long submitted = System.nanoTime() - 3_000_000_000L;
        var sample = SessionActivity.read(null, new long[0]);
        assertTrue(sample.time() - submitted >= 3_000_000_000L);
        assertEquals(-1, sample.cores());
        assertFalse(sample.due(sample.time() + 999_999_999L));
        assertTrue(sample.due(sample.time() + 1_000_000_000L));
        assertEquals(Runtime.getRuntime().maxMemory(), sample.limit());
    }

    @Test
    void processClockCanSpanManyCoresButOneThreadCannot() {
        assertEquals(2.5, SessionActivity.cores(100, 350, 100));
        assertEquals(-1, SessionActivity.cores(-1, 0, 100));
        assertEquals(-1, SessionActivity.cores(100, 10, 100));
        assertEquals(-1, SessionActivity.cores(100, 200, 0));
        var best = SessionActivity.busiest(Map.of(1L, 500L, 2L, 20L, 3L, 50L),
                Map.of(1L, 510L, 2L, 95L, 4L, 600L), 100L);
        assertEquals(2, best.id());
        assertEquals(0.75, best.fraction());
        assertEquals(1, SessionActivity.busiest(Map.of(1L, 10L), Map.of(1L, 120L), 100L).fraction());
    }

    @Test
    void lowFramesUseTheSlowestOnePercent() {
        long[] frames = new long[200];
        Arrays.fill(frames, 10_000_000);
        frames[0] = 60_000_000;
        frames[99] = 20_000_000;
        assertEquals(25, SessionActivity.low(frames));
        assertEquals(-1, SessionActivity.low(new long[99]));
    }

    @Test
    void plotKeepsSpikesAndLeavesGapsEmpty() {
        FrameHistory history = new FrameHistory();
        history.add(1, 60_000_000);
        history.add(2, 1_000_000);
        assertEquals(60_000_000, history.peak(0));
        history.add(1 + 3 * FrameHistory.SLICE, 20_000_000);
        assertEquals(60_000_000, history.peak(3));
        assertEquals(0, history.peak(1));
        assertEquals(20_000_000, history.peak(0));
        history.add(1 + 68 * FrameHistory.SLICE, 10_000_000);
        assertEquals(10_000_000, history.peak(0));
        assertEquals(0, history.peak(3));
    }

    @Test
    void samplingIsBoundedInTimeAndSpaceAndCopiesDoNotChange() {
        FrameHistory history = new FrameHistory();
        long now = 0;
        for (int i = 0; i < 4600; i++) {
            history.add(now += 500_000, 500_000);
        }
        long[] old = history.snapshot();
        assertEquals(4096, old.length);
        for (int i = 0; i < 500; i++) {
            history.add(now += 10_000_000, 10_000_000);
        }
        assertEquals(500, history.snapshot().length);
        assertEquals(100, SessionActivity.low(history.snapshot()));
        assertEquals(2000, SessionActivity.low(old));
        for (int i = 0; i < 100; i++) {
            history.add(now += 100_000_000, 100_000_000);
        }
        assertEquals(100, history.snapshot().length);
        assertEquals(10, SessionActivity.low(history.snapshot()));
    }

    @Test
    void aThousandFramesASecondAreNotOneHitch() {
        FrameHistory h = new FrameHistory();
        long now = 1_000_000_000L;
        for (int i = 0; i < 9000; i++) {
            long dt = i % 50 == 0 ? 3_500_000 : 900_000; // twenty ticks a second
            h.add(now += dt, dt);
        }
        assertEquals(952_000, h.mean(), 20_000);
        assertEquals(3_500_000, h.usualPeak());
        for (int age = 0; age < FrameHistory.BARS; age++) org.junit.jupiter.api.Assertions.assertFalse(FrameHistory.slow(h.peak(age), h.usualPeak()));
        h.add(now += 40_000_000, 40_000_000);
        org.junit.jupiter.api.Assertions.assertTrue(FrameHistory.slow(h.peak(0), h.usualPeak()));
        assertEquals(3_500_000, h.usualPeak());
    }
}
