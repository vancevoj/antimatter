package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.BufferBuilder;

@Mixin(Tessellator.class)
abstract class EmptyBatch {
    @Inject(method="draw",at=@At("HEAD"),cancellable=true)
    private void am$empty(CallbackInfo ci) {
        if (!Feature.EMPTY_BATCH.on()) return;
        BufferBuilder vertices=((Tessellator)(Object)this).getBuffer();
        if (vertices.getVertexCount()!=0) return;
        vertices.finishDrawing();
        vertices.reset();
        ci.cancel();
    }
}
