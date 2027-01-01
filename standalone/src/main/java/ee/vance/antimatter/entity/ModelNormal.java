package ee.vance.antimatter.entity;

/** Vanilla 1.12.2 casts before scaling the normal in BufferBuilder. */
final class ModelNormal {
    static float pack(float component) { return (int) component; }
}
