package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value=Tessellator.class,priority=1100)
abstract class EmptyBatch {
    @Shadow private int vertexCount,rawBufferIndex;
    @Shadow private boolean isDrawing;
    @Shadow private void reset() { throw new AssertionError(); }

    @Inject(method="draw",at=@At("HEAD"),cancellable=true)
    private void am$empty(CallbackInfoReturnable<Integer> ci) {
        if (vertexCount!=0 || rawBufferIndex!=0 || !isDrawing || !Feature.EMPTY_BATCH.on()) return;
        isDrawing=false;
        reset();
        ci.setReturnValue(0);
    }
}
