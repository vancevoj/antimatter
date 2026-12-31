package ee.vance.antimatter.machine;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DistantRatioTest {
    public interface Configs { Pool multiThreading(); }
    public interface Pool { Ratio<Double> threadRuntimeRatio(); }
    public interface Ratio<T> {
        T getApiValue();
        T getValue();
        T getTrueValue();
        T getMinValue();
        T getMaxValue();
        boolean getCanBeOverrodeByApi();
        boolean setValue(T number, String owner);
        boolean clearValue();
    }

    private static class Fake implements Ratio<Double> {
        Double saved = 1.0, applied, min = 0.05, max = 1.0;
        boolean allowed = true, accept = true, throwsAfterSet;
        int writes, clears;

        public Double getApiValue() { return applied; }
        public Double getValue() { return applied != null ? applied : saved; }
        public Double getTrueValue() { return saved; }
        public Double getMinValue() { return min; }
        public Double getMaxValue() { return max; }
        public boolean getCanBeOverrodeByApi() { return allowed; }

        public boolean setValue(Double n, String name) {
            assertEquals("Antimatter", name);
            writes++;
            if (accept) applied = n;
            if (throwsAfterSet) throw new IllegalStateException("Listener failed");
            return accept;
        }

        public boolean clearValue() {
            clears++;
            applied = null;
            return true;
        }

        DistantRatio open() throws Exception {
            Configs configs = () -> () -> this;
            return DistantRatio.open(Configs.class, configs);
        }
    }

    @Test
    void changesOnlyTheTemporaryOverride() throws Exception {
        var f = new Fake();
        var ratio = f.open();
        assertTrue(ratio.reduce());
        assertEquals(0.5, f.applied);
        assertEquals(1.0, f.saved);
        assertTrue(ratio.current());
        assertFalse(ratio.reduce());
        assertTrue(ratio.release());
        assertTrue(ratio.release());
        assertEquals(1, f.clears);
        assertEquals(1.0, f.getValue());
    }

    @Test
    void declinesExternalOrUnavailableSettings() throws Exception {
        var f = new Fake();
        f.applied = 0.5;
        assertNull(f.open());
        f.applied = null;
        f.allowed = false;
        assertNull(f.open());
        f.allowed = true;
        for (double value : new double[]{Double.NaN, 0.25, 0.1, 1.1}) {
            f.saved = value;
            assertNull(f.open());
        }
        f.saved = 0.9;
        var ratio = f.open();
        f.applied = 0.4;
        assertFalse(ratio.reduce());
        assertTrue(ratio.release());
        assertEquals(0, f.writes + f.clears);
    }

    @Test
    void refusesToClearANewOwnerEvenAtTheSameNumber() throws Exception {
        var f = new Fake();
        var ratio = f.open();
        assertTrue(ratio.reduce());
        var ours = f.applied;
        f.applied = Double.valueOf("0.5");
        assertNotSame(ours, f.applied);
        assertFalse(ratio.current());
        assertFalse(ratio.release());
        assertEquals(0, f.clears);
        assertEquals(0.5, f.applied);
    }

    @Test
    void respectsLiveSavedValuesAndLimits() throws Exception {
        var f = new Fake();
        f.saved = 0.4;
        var ratio = f.open();
        assertTrue(ratio.reduce());
        assertEquals(0.25, f.applied);
        f.saved = 0.9;
        assertFalse(ratio.current());
        assertTrue(ratio.release());
        assertEquals(0.9, f.getValue());
        assertFalse(ratio.reduce());
        f.min = 0.6;
        f.max = 0.55;
        assertFalse(f.open().reduce());
        f.max = null;
        assertTrue(f.open().reduce());
        assertEquals(0.6, f.applied);
    }

    @Test
    void cleanupHandlesRefusalAndPartialFailure() throws Exception {
        var f = new Fake();
        f.accept = false;
        var ratio = f.open();
        assertFalse(ratio.reduce());
        assertFalse(ratio.release());
        assertEquals(0, f.clears);
        f.accept = true;
        f.throwsAfterSet = true;
        assertThrows(ReflectiveOperationException.class, ratio::reduce);
        assertTrue(ratio.release());
        assertEquals(1, f.clears);
    }

    @Test
    void recoveryHonorsTheSavedCeilingAndAnyChangeToIt() throws Exception {
        var f = new Fake();
        f.saved = 0.8;
        var ratio = f.open();
        assertTrue(ratio.reduce());
        assertTrue(ratio.relax());
        assertEquals(0.6, f.applied, 1e-9);
        assertEquals(0.8, f.saved);
        f.saved = 0.55;
        assertFalse(ratio.relax());
        assertEquals(2, f.writes);
        assertTrue(ratio.release());
        assertEquals(0.55, f.getValue());
    }

    @Test
    void releaseAfterFailedUpdateRecognizesEitherOfOurTokens() throws Exception {
        for (boolean wrote : new boolean[]{false, true}) {
            var f = new Fake();
            var ratio = f.open();
            assertTrue(ratio.reduce());
            f.accept = wrote;
            f.throwsAfterSet = true;
            assertThrows(ReflectiveOperationException.class, ratio::relax);
            assertEquals(wrote ? 0.75 : 0.5, f.applied);
            assertTrue(ratio.release());
            assertNull(f.applied);
            assertEquals(1, f.clears);
        }
    }

    @Test
    void failedUpdateCannotAuthorizeClearingAnEqualForeignValue() throws Exception {
        var f = new Fake();
        var ratio = f.open();
        assertTrue(ratio.reduce());
        f.accept = false;
        assertFalse(ratio.relax());
        f.applied = Double.valueOf("0.75");
        assertFalse(ratio.release());
        assertEquals(0, f.clears);
        assertEquals(0.75, f.applied);
    }
}
