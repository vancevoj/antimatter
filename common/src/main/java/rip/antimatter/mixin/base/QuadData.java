package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.BakedQuad;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(BakedQuad.class)
abstract class QuadData {
    @Shadow @Final @Mutable protected int[] vertexData;
    @Inject(method="<init>",at=@At("RETURN"))
    private void am$share(CallbackInfo ci) {
        if (Feature.MEM_MODELS.on() && ((Object)this).getClass()==BakedQuad.class && vertexData!=null)
            vertexData=rip.antimatter.early.QuadPool.same(vertexData);
    }
}
