package ee.vance.antimatter.mixin.buildqueue;

import ee.vance.antimatter.modern.Builders;
import net.minecraft.client.renderer.RenderBuffers;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** chunks.buildQueue: the game sets 8.8 MB aside for every thread of the processor; our builders bring their own when they need it. */
@Mixin(RenderBuffers.class)
abstract class PacksMixin {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SectionBufferBuilderPool;allocate(I)Lnet/minecraft/client/renderer/SectionBufferBuilderPool;"))
    private int antimatter$packs(int threads) {
        return Builders.packs(threads);
    }
}
