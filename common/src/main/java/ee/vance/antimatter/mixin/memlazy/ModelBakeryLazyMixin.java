package ee.vance.antimatter.mixin.memlazy;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.LazyModels;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.UnbakedModel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import net.minecraft.resources.ResourceLocation;
import java.util.Map;
import java.util.function.Consumer;

/**
 * bakeModels bakes nothing up front: its loop body is kept and run for one key the first time that model is asked for
 * (LazyModels). Everything else in bakeModels (other mods' code at its head and return) runs as usual.
 */
@Mixin(ModelBakery.class)
public abstract class ModelBakeryLazyMixin {
    @Shadow
    @Final
    private Map<ResourceLocation, UnbakedModel> topLevelModels;

    @Shadow
    @Final
    @Mutable
    private Map<ResourceLocation, BakedModel> bakedTopLevelModels;

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(method = "bakeModels", at = @At(value = "INVOKE", target = "Ljava/util/Set;forEach(Ljava/util/function/Consumer;)V"))
    private void antimatter$lazyLoop(java.util.Set keys, Consumer loop) {
        Map<ResourceLocation, BakedModel> original = this.bakedTopLevelModels;
        try {
            if (keys == this.topLevelModels.keySet() && this.bakedTopLevelModels.isEmpty() && LazyModels.usable()) {
                LazyModels.BakedMap m = LazyModels.begin((ModelBakery) (Object) this, loop, this.topLevelModels);
                this.bakedTopLevelModels = m;
                LazyModels.installed(m);
                return;
            }
        } catch (Throwable t) {
            this.bakedTopLevelModels = original;
            LazyModels.abort((ModelBakery) (Object) this);
            Guard.fail(Feature.MEM_LAZY_MODELS, t);
        }
        keys.forEach(loop);
    }
}
