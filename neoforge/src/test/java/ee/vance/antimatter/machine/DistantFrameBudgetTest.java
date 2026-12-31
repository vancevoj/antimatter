package ee.vance.antimatter.machine;

import org.junit.jupiter.api.Test;
import java.util.Map;

import static ee.vance.antimatter.machine.DistantFrameBudget.*;
import static ee.vance.antimatter.machine.DistantFrameBudget.Action.*;
import static org.junit.jupiter.api.Assertions.*;

class DistantFrameBudgetTest {
    // Recorded desktop factory percentiles in ms, unknown display target fallback.
    private static final Sample PRESSURE = new Sample(5.157, 11.425, 16.67);
    private static final Sample SMOOTH = new Sample(3.287, 6.023, 16.67);

    private static Policy trial() {
        Policy p = new Policy();
        assertTrue(p.needsCpu(PRESSURE));
        assertEquals(KEEP, p.observe(PRESSURE, 7.5));
        assertEquals(REDUCE, p.observe(PRESSURE, 6.5));
        assertTrue(p.limited());
        return p;
    }

    @Test
    void pressureNeedsConsecutiveWindowsAndActiveGeneration() {
        var p = new Policy();
        assertFalse(ee.vance.antimatter.core.Feature.DISTANT_PACING.defaultOn);
        assertFalse(p.needsCpu(SMOOTH));
        assertTrue(new Sample(30, 44, 16.67).pressure());
        assertFalse(new Sample(30, 44, 33.33).pressure());
        for (int n = 0; n < 5; n++) {
            assertEquals(KEEP, p.observe(PRESSURE, 0));
            assertEquals(KEEP, p.observe(PRESSURE, 4));
            assertEquals(KEEP, p.observe(SMOOTH, 4));
            assertEquals(KEEP, p.observe(PRESSURE, Double.NaN));
        }
        assertFalse(p.limited());
    }

    @Test
    void keepsAnImprovementOnlyUntilRecovery() {
        var p = trial();
        assertEquals(KEEP, p.observe(SMOOTH, 3.5));
        assertEquals(ACCEPT, p.observe(SMOOTH, 3.4));
        assertTrue(p.limited());
        assertEquals(KEEP, p.observe(PRESSURE, 3.4));
        assertEquals(KEEP, p.observe(SMOOTH, 3.4));
        assertEquals(KEEP, p.observe(SMOOTH, 3.4));
        assertEquals(RESTORE, p.observe(SMOOTH, 3.4));
        assertFalse(p.limited());
    }

    @Test
    void avoidsTreatingUnrelatedSceneChangesAsSuccess() {
        var p = trial();
        assertEquals(KEEP, p.observe(SMOOTH, 7));
        assertEquals(REVERT, p.observe(SMOOTH, 7));
        for (int i = 0; i < 30; i++) {
            assertFalse(p.needsCpu(PRESSURE));
            assertEquals(KEEP, p.observe(PRESSURE, 8));
        }
        assertTrue(p.needsCpu(PRESSURE));
        assertFalse(p.limited());
        assertEquals(RESTORE, trial().observe(PRESSURE, 0));
        assertEquals(RESTORE, trial().observe(PRESSURE, Double.NaN));
    }

    @Test
    void restoresWhenLowsGetWorseEvenWithFasterMedian() {
        var p = trial();
        var smoothButSpiky = new Sample(3.2, 14, 16.67);
        p.observe(smoothButSpiky, 3);
        assertEquals(REVERT, p.observe(smoothButSpiky, 3));
        p = trial();
        p.observe(PRESSURE, 3);
        assertEquals(REVERT, p.observe(PRESSURE, 3));
    }

    @Test
    void isolatedHitchDoesNotTriggerARequest() {
        var window = new DistantFrameBudget();
        assertNull(window.record(300_000_000L, 16.67));
        for (int i = 0; i < 169; i++) assertNull(window.record(10_000_000L, 16.67));
        var sample = window.record(10_000_000L, 16.67);
        assertEquals(10.125, sample.median());
        assertEquals(10.125, sample.p95());
        assertFalse(sample.pressure());
        assertNull(window.record(5_000_000L, 16.67));
    }

    @Test
    void workerSamplesCountOnlySharedIdsAndRejectStaleSnapshots() {
        var a = new DistantPacing.Workers(0, Map.of(1L, 40L, 2L, 90L, 3L, 10L));
        var b = new DistantPacing.Workers(WINDOW, Map.of(1L, 1_500_000_040L, 3L, 0L, 4L, 9_000_000_000L));
        assertEquals(0.75, b.since(a));
        assertTrue(Double.isNaN(new DistantPacing.Workers(3 * WINDOW, b.nanos()).since(a)));
    }
}
