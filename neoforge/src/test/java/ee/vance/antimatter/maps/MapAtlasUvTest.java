package ee.vance.antimatter.maps;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Why the map atlas is an array texture and not a 2D page: with a 2D page the map's UVs become {@code (x + u * 128) / size},
 * and the offset costs low bits, so an interpolated sample near a texel edge can land in the neighbouring texel. The
 * array keeps the map's own UVs (exact by construction); the layer travels in the color bytes and must decode exactly.
 */
class MapAtlasUvTest {
    @Test
    void offsetPageUvsCanPickAnotherTexel() {
        Random r = new Random(20261215L);
        long bad = 0;
        for (int i = 0; i < 200000; i++) {
            float t = Math.min(0.999f, (r.nextInt(128) + (r.nextBoolean() ? 1e-6f : -1e-6f) * r.nextFloat()) / 128f);
            int own = (int) Math.floor(t * 128f);
            float u0 = 896 / 2048f;
            float u1 = (896 + 128) / 2048f;
            int atlas = (int) Math.floor((u0 + t * (u1 - u0)) * 2048f) - 896;
            bad += atlas != own ? 1 : 0;
        }
        System.out.println("2D page: " + bad + " of 200000 near-edge samples picked another texel");
        assertEquals(true, bad > 0);
    }

    @Test
    void layerColorDecodesExactly() {
        for (int layer = 0; layer < 65536; layer++) {
            int argb = 0xFF000000 | (layer & 0xFF) << 16 | (layer >> 8 & 0xFF) << 8;
            // the shader's view: normalized unsigned bytes, decoded with round(c * 255)
            float red = ((argb >> 16) & 0xFF) / 255f;
            float green = ((argb >> 8) & 0xFF) / 255f;
            int decoded = Math.round(red * 255f) + 256 * Math.round(green * 255f);
            assertEquals(layer, decoded);
        }
    }
}
