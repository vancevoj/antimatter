package ee.vance.antimatter.scale;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.early.HardwareDefaults.GpuKind;
import ee.vance.antimatter.machine.Machine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What the shader pack add-on hears about Fast Rendering: the player's choice on a graphics card, nothing anywhere else. */
class FastRenderingRuleTest {
    @Test
    void whatTheFileSaysCountsOnlyOnAGraphicsCard() {
        GpuKind kind = Machine.gpuKind;
        String mode = Config.fastRendering;
        try {
            for (GpuKind k : GpuKind.values()) {
                Machine.gpuKind = k;
                boolean card = k == GpuKind.DISCRETE;
                String[] modes = {"auto", "off", "67", "58", "50", "40", "33", "25"};
                int[] heard = {1, 0, 67, 58, 50, 40, 33, 25};
                for (int i = 0; i < modes.length; i++) {
                    Config.fastRendering = modes[i];
                    assertEquals(card ? heard[i] : 0, ShaderBridge.fastRendering(), k + " " + modes[i]);
                }
            }
        } finally {
            Machine.gpuKind = kind;
            Config.fastRendering = mode;
        }
    }
}
