package ee.vance.antimatter.model;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Models drawn with a part of a shared texture: where the sprite lies. This version writes them vertex by vertex, so nothing is ever unwrapped. */
final class Sprites {
    private Sprites() {
    }

    /** The writer behind a wrapper that only moves texture places, or null. */
    VertexConsumer unwrap(VertexConsumer wrapped) {
        return null;
    }

    static Sprites make() {
        return null;
    }

    /** For the self-test: a writer that moves texture places, or null. */
    static VertexConsumer test(VertexConsumer to) {
        return null;
    }

    float u(float u) {
        return u;
    }

    float v(float v) {
        return v;
    }
}
