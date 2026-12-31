package ee.vance.antimatter.model;

import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.SpriteCoordinateExpander;
import net.minecraft.client.renderer.texture.UvMapping;

/** Models drawn with a part of a shared texture (chests, signs, shields): the place of the sprite is worked in while writing. */
final class Sprites {
    private UvMapping to;

    private Sprites() {
    }

    static Sprites make() {
        return new Sprites();
    }

    /** The writer behind a wrapper that only moves texture places, or null. */
    VertexConsumer unwrap(VertexConsumer wrapped) {
        if (wrapped.getClass() != SpriteCoordinateExpander.class) return null;
        SpriteCoordinateExpander w = (SpriteCoordinateExpander) wrapped;
        to = w.mapping();
        return w.delegate();
    }

    /** For the self-test: a writer that moves texture places. */
    static VertexConsumer test(VertexConsumer to) {
        return new UvMapping() {
            @Override
            public float getU(float u) {
                return 0.251953125F + (0.314453125F - 0.251953125F) * u;
            }

            @Override
            public float getV(float v) {
                return 0.6875F + (0.7421875F - 0.6875F) * v;
            }
        }.wrap(to);
    }

    float u(float u) {
        return to.getU(u);
    }

    float v(float v) {
        return to.getV(v);
    }
}
