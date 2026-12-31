package ee.vance.antimatter.frame;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WholeViewTest {
    @Test
    void oneWalkAfterTheLastSectionAndNoneWithoutNews() {
        long t = 1_000_000_000L, calm = WholeView.CALM;
        assertFalse(WholeView.due(t));
        for (int i = 0; i < 50; i++) {
            WholeView.built(t += calm / 3);
            assertFalse(WholeView.due(t + calm / 2), "they still come");
        }
        assertTrue(WholeView.due(t + calm));
        assertFalse(WholeView.due(t + 2 * calm), "once");
        // The walk has found more: again, and then it is over.
        WholeView.built(t += 3 * calm);
        assertTrue(WholeView.due(t + calm));
        assertFalse(WholeView.due(t + 100 * calm));
    }
}
