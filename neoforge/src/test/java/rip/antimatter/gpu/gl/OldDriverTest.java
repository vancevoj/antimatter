package rip.antimatter.gpu.gl;

import org.junit.jupiter.api.Test;
import rip.antimatter.core.Feature;

import static org.junit.jupiter.api.Assertions.*;

class OldDriverTest {
    @Test
    void whatDrawsStaysOutAndTheRestGoesOn() {
        for (Feature f : new Feature[]{Feature.FRAME_SYNC, Feature.RENDER_SCALE, Feature.ANTI_ALIAS, Feature.DISTANT_LAND, Feature.TERRAIN_COMPACT, Feature.TERRAIN_OCCLUSION}) assertTrue(OldDriver.draws(f), f.id);
        for (Feature f : new Feature[]{Feature.LOADING_FADE, Feature.TAB_STAR, Feature.DISCORD, Feature.MOUSE_RESAMPLE, Feature.LIMIT_WORKERS}) assertFalse(OldDriver.draws(f), f.id);
        for (Feature f : Feature.values()) if (f.id.startsWith("sim.") || f.id.startsWith("worldgen.") || f.id.startsWith("mem.") || f.id.startsWith("boot.")) assertFalse(OldDriver.draws(f), f.id);
    }
}
