package ee.vance.antimatter.chunks;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TerrainBurstTest {
    @Test void boundUploadWorkOnShortFrames() {
        assertEquals(320_000L, UploadBudget.terrainBurst(Double.NaN));
        assertEquals(320_000L, UploadBudget.terrainBurst(0));
        assertEquals(80_000L, UploadBudget.terrainBurst(310_000));
        assertEquals(200_000L, UploadBudget.terrainBurst(1_000_000));
        assertEquals(320_000L, UploadBudget.terrainBurst(3_000_000));
    }
}
