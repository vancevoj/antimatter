package ee.vance.antimatter.mixin.memlazy;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.LazyModels;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.UnbakedModel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Map;
import java.util.function.BiConsumer;

/**
 * bakeModels bakes nothing up front: its loop body is kept and run for one key the first time that model is asked for
 * (LazyModels). Everything else in bakeModels (other mods' code at its head and return) runs as usual.
 */
@Mixin(ModelBakery.class)
public abstract class ModelBakeryLazyMixin {
    @Shadow
    @Final
    private Map<ModelResourceLocation, UnbakedModel> topLevelModels;

    @Shadow
    @Final
    @Mutable
    private Map<ModelResourceLocation, BakedModel> bakedTopLevelModels;

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Redirect(method = "bakeModels", at = @At(value = "INVOKE", target = "Ljava/util/Map;forEach(Ljava/util/function/BiConsumer;)V"))
    private void antimatter$lazyLoop(Map map, BiConsumer loop) {
        try {
            if (map == this.topLevelModels && this.bakedTopLevelModels.isEmpty() && LazyModels.usable()) {
                LazyModels.BakedMap m = LazyModels.begin((ModelBakery) (Object) this, loop, this.topLevelModels);
                this.bakedTopLevelModels = m;
                LazyModels.installed(m);
                return;
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_LAZY_MODELS, t);
        }
        map.forEach(loop);
    }
}
