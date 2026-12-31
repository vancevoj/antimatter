package ee.vance.antimatter.oled;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class IndoorViewTest {
    @Test
    void onlyOneFreshDecisionPerFrame() {
        IndoorView v = new IndoorView();
        v.accept(true);
        assertFalse(v.take());
        v.begin();
        v.accept(true);
        assertTrue(v.take());
        assertFalse(v.take());
        v.end();
        v.begin();
        assertFalse(v.take());
        v.accept(true);
        assertFalse(v.take());
    }

    @Test
    void secondaryPassesAndUncertainViewsKeepDrawing() {
        IndoorView v = new IndoorView();
        v.begin();
        v.accept(true);
        v.accept(true);
        assertFalse(v.take());
        v.begin();
        v.accept(false);
        assertFalse(v.take());
        v.begin();
        v.accept(true);
        v.end();
        assertFalse(v.take());
    }
}
