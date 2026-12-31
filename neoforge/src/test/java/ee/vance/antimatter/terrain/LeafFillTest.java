package ee.vance.antimatter.terrain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class LeafFillTest {
    @Test void onlyBackedFacesGainDepth() {
        for (int face = 0; face < 6; face++) {
            int back = 1 << (face ^ 1);
            int edge = LeafFill.variant(back, face, -16, 255, 32);
            int dense = LeafFill.variant(63 ^ (1 << face), face, -16, 255, 32);
            assertEquals(-1, LeafFill.variant(63 ^ back, face, -16, 255, 32));
            assertTrue(edge == 0 || edge == 1);
            assertEquals(edge + 2, dense);
            assertEquals(-1, LeafFill.variant(0, face, 2, 1, 3));
        }
    }

    @Test void keepOriginalTexelsAndFillGapsWithDarkerOffsets() {
        int[] src = new int[256];
        int white = 0xffffffff;
        src[5 * 16 + 3] = white;
        src[11 * 16 + 9] = white;
        assertEquals(0xffa3a3a3, LeafFill.pixel(src, 16, 0, 0, 0));
        assertEquals(0, LeafFill.pixel(src, 16, 0, 0, 1));
        src[5 * 16 + 3] = 0;
        assertEquals(0, LeafFill.pixel(src, 16, 0, 0, 0));
        assertEquals(0xff656565, LeafFill.pixel(src, 16, 0, 0, 2));
        for (int layer = 0; layer < 4; layer++) {
            for (int px : new int[]{0xff123456, 0xaa765432}) {
                src[0] = px;
                assertEquals(px, LeafFill.pixel(src, 16, 0, 0, layer));
            }
        }
    }

    @Test void neverOverwriteSpritesOrClaimPartialTiles() {
        var space = new LeafFill.Space(64, 32);
        space.occupy(8, 0, 16, 15);
        int slot = space.take(32);
        assertEquals(32, space.x(slot));
        assertEquals(0, space.y(slot));
        assertEquals(-1, space.take(32));
        assertEquals(4, space.take(16));
        assertEquals(5, space.take(16));
        assertEquals(-1, space.take(16));
    }
}
