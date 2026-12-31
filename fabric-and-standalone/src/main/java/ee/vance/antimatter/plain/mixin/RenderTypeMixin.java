package ee.vance.antimatter.plain.mixin;

import net.minecraft.client.renderer.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Numbers the chunk layers in their drawing order. */
@Mixin(RenderType.class)
abstract class RenderTypeMixin {
    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void antimatter$number(CallbackInfo ci) {
        int i = 0;
        for (RenderType t : RenderType.chunkBufferLayers()) t.chunkLayerId = i++;
    }
}
