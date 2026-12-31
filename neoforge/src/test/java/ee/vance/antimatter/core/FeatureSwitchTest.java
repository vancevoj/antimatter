package ee.vance.antimatter.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Menu switches must never turn on a feature whose mixins are not applied, or one switched off for the session. */
class FeatureSwitchTest {
    @Test
    void runtimeSwitchesRespectStartupAndGuard() {
        Feature.snapshotStart();

        // Grouped, off at startup: its mixins were skipped, so on only from the next launch.
        Feature skipped = Feature.BOOT_ATLAS_CACHE;
        assertFalse(skipped.onAtStart());
        assertFalse(Config.setFeature(skipped, true));
        assertFalse(skipped.on());
        assertTrue(Config.setFeature(skipped, false));

        // Grouped, on at startup: off and on again work live.
        Feature grouped = Feature.HUD;
        assertTrue(grouped.onAtStart());
        assertTrue(Config.setFeature(grouped, false));
        assertFalse(grouped.on());
        assertTrue(Config.setFeature(grouped, true));
        assertTrue(grouped.on());

        // Switched off for the session (compat rule, failed self-test, failure): the menu cannot bring it back,
        // and the mixin decision still sees the startup state, so a group is never applied in halves.
        Guard.disable(grouped, "test");
        assertFalse(grouped.on());
        assertFalse(Config.setFeature(grouped, true));
        assertFalse(grouped.on());
        assertTrue(grouped.onAtStart());

        // No mixin group: on works live unless blocked.
        Feature free = Feature.BOOT_CLASSCACHE;
        assertTrue(Config.setFeature(free, true));
        assertTrue(free.on());
        Guard.fail(free, new RuntimeException("test"));
        assertFalse(Config.setFeature(free, true));
        assertFalse(free.on());
    }
}
