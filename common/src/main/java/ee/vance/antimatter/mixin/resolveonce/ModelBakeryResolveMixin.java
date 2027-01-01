package ee.vance.antimatter.mixin.resolveonce;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.stage.ResolveOnce;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.resources.model.ModelResourceLocation;

import java.util.Collection;
import java.util.Map;
import java.util.function.Consumer;

/** {@code boot.resolveOnce}: the closing parent resolution of every top-level model runs once per model object. */
@Mixin(ModelBakery.class)
public abstract class ModelBakeryResolveMixin {
    @Shadow
    @Final
    private Map<ResourceLocation, UnbakedModel> unbakedCache;

    @Unique
    private final java.util.Set<Object> antimatter$loaded = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

    /** A block state model object shared by many states has its dependencies loaded once; later states only register. */
    @Inject(method = "cacheAndQueueDependencies", at = @At("HEAD"), cancellable = true)
    private void antimatter$loadOnce(ResourceLocation location, UnbakedModel model, CallbackInfo ci) {
        if (ResolveOnce.alreadyLoaded(antimatter$loaded, model, unbakedCache, (ModelBakery) (Object) this)) {
            unbakedCache.put(location, model);
            ci.cancel();
        }
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/Collection;forEach(Ljava/util/function/Consumer;)V"))
    private void antimatter$resolveOnce(Collection<?> models, Consumer<Object> action, Operation<Void> original) {
        Collection<?> once = ResolveOnce.distinct(models);
        original.call(once, action);
    }
}
