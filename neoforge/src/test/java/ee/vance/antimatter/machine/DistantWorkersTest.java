package ee.vance.antimatter.machine;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DistantWorkersTest {
    public interface Configs {
        Pool multiThreading();
    }
    public interface Pool {
        Count<Integer> threadCount();
    }
    public interface Count<T> {
        T getMinValue();
        T getMaxValue();
        T getValue();
        T getApiValue();
        boolean getCanBeOverrodeByApi();
        boolean setValue(T number, String owner);
    }

    private static final class Fake implements Count<Integer> {
        int attempts;
        Integer override;
        Integer min = 1;
        Integer max = 20;
        int saved = 7;
        boolean allowed = true;
        boolean accept = true;

        public Integer getMinValue() { return min; }
        public Integer getMaxValue() { return max; }
        public Integer getApiValue() { return override; }
        public boolean getCanBeOverrodeByApi() { return allowed; }
        public Integer getValue() { return override == null ? saved : override; }
        public boolean setValue(Integer n, String owner) {
            assertEquals("Antimatter", owner);
            attempts++;
            if (accept) override = n;
            return accept;
        }

        int run() throws ReflectiveOperationException {
            Configs configs = () -> () -> this;
            return DistantWorkers.limit(Configs.class, configs);
        }
    }

    @Test
    void singleSessionLimit() throws Exception {
        Fake c = new Fake();
        assertEquals(7, c.run());
        assertEquals(7, c.saved);
        assertEquals(2, c.getValue());
        assertEquals(0, c.run());
        assertEquals(1, c.attempts);
    }

    @Test
    void keepsLowerSettingsAndExistingOverrides() throws Exception {
        Fake c = new Fake();
        c.saved = 1;
        assertEquals(0, c.run());
        c.saved = 2;
        assertEquals(0, c.run());
        c.saved = 10;
        c.override = 8;
        assertEquals(0, c.run());
        assertEquals(8, c.getValue());
        assertEquals(0, c.attempts);
    }

    @Test
    void checksPermissionsAndBounds() throws Exception {
        Fake c = new Fake();
        c.allowed = false;
        assertEquals(0, c.run());
        c.allowed = true;
        c.min = 3;
        assertEquals(0, c.run());
        c.min = null;
        c.max = 1;
        assertEquals(0, c.run());
        assertEquals(0, c.attempts);
        c.max = null;
        c.accept = false;
        assertEquals(0, c.run());
        assertEquals(1, c.attempts);
        assertEquals(7, c.getValue());
    }
}
