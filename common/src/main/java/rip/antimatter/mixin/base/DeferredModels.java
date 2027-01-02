package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.ModelBakery;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.block.model.*;

@Mixin(ModelBakery.class)
abstract class DeferredModels {
    @Shadow private IBakedModel bakeModel(ModelBlock model,ModelRotation rotation,boolean uvLock) { throw new AssertionError(); }

    @Redirect(method={"bakeItemModels","createRandomModelForVariantList"},at=@At(value="INVOKE",
            target="Lnet/minecraft/client/renderer/block/model/ModelBakery;bakeModel(Lnet/minecraft/client/renderer/block/model/ModelBlock;Lnet/minecraft/client/renderer/block/model/ModelRotation;Z)Lnet/minecraft/client/renderer/block/model/IBakedModel;"),require=0)
    private IBakedModel am$later(ModelBakery owner,ModelBlock model,ModelRotation rotation,boolean lock) {
        if (!Feature.MEM_LAZY_MODELS.on() || owner.getClass()!=ModelBakery.class)
            return bakeModel(model,rotation,lock);
        return new rip.antimatter.early.LazyModel(() -> {
            synchronized(owner) { return bakeModel(model,rotation,lock); }
        });
    }
}
