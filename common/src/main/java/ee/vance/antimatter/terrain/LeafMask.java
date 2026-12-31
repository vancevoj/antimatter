package ee.vance.antimatter.terrain;

/** One bit per shared face, in Direction order. Each leaf removes its own side of the join. */
final class LeafMask {
    private LeafMask() {}

    interface Patch {
        boolean leaf(int x, int y, int z);
    }

    static int shared(int x, int y, int z, Patch patch) {
        int mask = 0;
        if (patch.leaf(x, y - 1, z)) mask |= 1;
        if (patch.leaf(x, y + 1, z)) mask |= 2;
        if (patch.leaf(x, y, z - 1)) mask |= 4;
        if (patch.leaf(x, y, z + 1)) mask |= 8;
        if (patch.leaf(x - 1, y, z)) mask |= 16;
        if (patch.leaf(x + 1, y, z)) mask |= 32;
        return mask;
    }
}
