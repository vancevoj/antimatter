package ee.vance.antimatter.scale;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RenderScaleDepthTest {
    @Test
    void depthBlitIsDeadOnlyBeforeAFullHandClear() {
        assertTrue(RenderScale.depthDead(true, false, true, true));
        // no hand (or the end of renderLevel): the depth stays for whatever comes next
        assertFalse(RenderScale.depthDead(false, false, true, true));
        // a scissored clear leaves depth outside the box
        assertFalse(RenderScale.depthDead(true, true, true, true));
        // glClear obeys the depth mask: with it off nothing is cleared
        assertFalse(RenderScale.depthDead(true, false, false, true));
        // another mod, frame splitting or a capture may sit between the blit and the clear
        assertFalse(RenderScale.depthDead(true, false, true, false));
    }

    @Test
    void measuredFullResolutionKeepsAReducedPlainTableValue() {
        assertFalse(RenderScale.useMeasured(false, 0, 90), "no measurement");
        assertFalse(RenderScale.useMeasured(false, 100, 90), "a measured off keeps the 90 percent table cell");
        assertTrue(RenderScale.useMeasured(false, 75, 90), "a measured reduction wins");
        assertTrue(RenderScale.useMeasured(false, 100, 100), "discrete: off either way");
        assertTrue(RenderScale.useMeasured(true, 100, 50), "shader packs keep the measured value");
    }
}
