package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.Tessellator;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.WorldRenderer;

@Mixin(Tessellator.class)
abstract class EmptyBatch {
    @Inject(method="draw",at=@At("HEAD"),cancellable=true)
    private void am$empty(CallbackInfo ci) {
        if (!Feature.EMPTY_BATCH.on()) return;
        WorldRenderer vertices=((Tessellator)(Object)this).getWorldRenderer();
        if (vertices.getVertexCount()!=0) return;
        vertices.finishDrawing();
        vertices.reset();
        ci.cancel();
    }
}
