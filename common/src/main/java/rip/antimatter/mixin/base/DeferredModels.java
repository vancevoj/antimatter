package rip.antimatter.mixin.base;

import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.client.resources.model.ModelRotation;
import rip.antimatter.core.Feature;
import net.minecraft.client.resources.model.ModelBakery;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.block.model.*;

@Mixin(ModelBakery.class)
abstract class DeferredModels {
    @Shadow private IBakedModel bakeModel(ModelBlock model,ModelRotation rotation,boolean uvLock) { throw new AssertionError(); }

    @Unique private final java.util.IdentityHashMap<ModelBlock, IBakedModel[]> am$variants = new java.util.IdentityHashMap<>();

    @Inject(method = "bakeBlockModels", at = @At("RETURN"), require = 0)
    private void am$done(CallbackInfo ci) { am$variants.clear(); }

    @Redirect(method = "bakeBlockModels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/model/ModelBakery;bakeModel(Lnet/minecraft/client/renderer/block/model/ModelBlock;Lnet/minecraft/client/resources/model/ModelRotation;Z)Lnet/minecraft/client/resources/model/IBakedModel;"), require = 0)
    private IBakedModel am$later(ModelBakery owner,ModelBlock model,ModelRotation rotation,boolean lock) {
        if (owner.getClass() != ModelBakery.class) return bakeModel(model, rotation, lock);
        IBakedModel[] cache = Feature.BOOT_MODEL_KEYS.on()
                ? am$variants.computeIfAbsent(model, unused -> new IBakedModel[32]) : null;
        int id = 2 * rotation.ordinal() + (lock ? 1 : 0);
        if (cache != null && cache[id] != null) return cache[id];
        IBakedModel value = Feature.MEM_LAZY_MODELS.on() ? new rip.antimatter.early.LazyModel(() -> {
            synchronized (owner) { return bakeModel(model, rotation, lock); }
        }) : bakeModel(model, rotation, lock);
        if (cache != null) cache[id] = value;
        return value;
    }
}
