package ee.vance.antimatter.terrain;

import java.util.Arrays;

/**
 * An uploaded offset depends only on the camera and the region slot. Changes in light direction,
 * draw order and mesh contents do not affect it. Prove coverage even for holes inside a slot range.
 */
final class ShadowOffsets {
    private long generation;
    private double x, y, z;
    private boolean ubo;

    boolean matches(double camX, double camY, double camZ, boolean uniform) {
        return generation != 0 && x == camX && y == camY && z == camZ && ubo == uniform;
    }

    boolean covers(Region region, int slot) {
        return region.shadowMark == generation && region.shadowSlots != null
                && (region.shadowSlots[slot >>> 6] & (1L << slot)) != 0;
    }

    void replace(double camX, double camY, double camZ, boolean uniform) {
        generation++;
        x = camX;
        y = camY;
        z = camZ;
        ubo = uniform;
    }

    void start(Region region) {
        region.shadowMark = generation;
        if (region.shadowSlots == null) region.shadowSlots = new long[4];
        else Arrays.fill(region.shadowSlots, 0L);
    }

    void add(Region region, int slot) {
        region.shadowSlots[slot >>> 6] |= 1L << slot;
    }
}
