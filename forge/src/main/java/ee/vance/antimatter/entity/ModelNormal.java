package ee.vance.antimatter.entity;

/** Forge scales the normal before the byte conversion, preserving sloped faces. */
final class ModelNormal {
    static float pack(float component) { return (byte) (component * 127F) / 127F; }
}
