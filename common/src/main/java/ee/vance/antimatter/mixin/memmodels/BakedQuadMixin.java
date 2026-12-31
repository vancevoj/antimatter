package ee.vance.antimatter.mixin.memmodels;

import ee.vance.antimatter.memory.ModelShare;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;

/** Lets ModelShare point a finished quad at the shared copy of its vertex array. */
@Mixin(BakedQuad.class)
public abstract class BakedQuadMixin implements ModelShare.QuadSlot {
    @Shadow
    @Final
    @Mutable
    protected int[] vertices;

    @Override
    public void antimatter$vertices(int[] v) {
        this.vertices = v;
    }

    @Override
    public int[] antimatter$rawVertices() {
        return this.vertices;
    }
}
