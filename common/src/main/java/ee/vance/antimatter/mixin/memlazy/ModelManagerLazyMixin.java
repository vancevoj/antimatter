package ee.vance.antimatter.mixin.memlazy;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.LazyModels;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.core.DefaultedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.function.BiFunction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * With lazy models, loadModels does not walk every block state to look up its model (which would bake them all): the
 * state map given to BlockModelShaper looks each state up on first use, against the map as it stands here (after
 * ModifyBakingResult), the moment vanilla takes its snapshot.
 */
@Mixin(ModelManager.class)
public abstract class ModelManagerLazyMixin {
    @Redirect(method = "loadModels", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/DefaultedRegistry;iterator()Ljava/util/Iterator;"))
    private Iterator<?> antimatter$skipDispatch(DefaultedRegistry<?> registry, net.minecraft.util.profiling.ProfilerFiller profiler,
                                                Map<?, ?> atlases, ModelBakery bakery) {
        try {
            if (bakery.getBakedTopLevelModels() instanceof LazyModels.BakedMap m && LazyModels.usable()) {
                LazyModels.dispatchSkipped(m);
                return Collections.emptyIterator();
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_LAZY_MODELS, t);
        }
        return registry.iterator();
    }

    @ModifyArg(method = "loadModels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/model/ModelBakery;bakeModels(Ljava/util/function/BiFunction;)V"))
    private BiFunction<ResourceLocation, Material, TextureAtlasSprite> antimatter$trackMissing(BiFunction<ResourceLocation, Material, TextureAtlasSprite> vanilla) {
        try {
            return LazyModels.usable() ? LazyModels.trackMissing(vanilla) : vanilla;
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_LAZY_MODELS, t);
            return vanilla;
        }
    }

    @ModifyArg(method = "loadModels", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/resources/model/ModelManager$ReloadState;<init>(Lnet/minecraft/client/resources/model/ModelBakery;Lnet/minecraft/client/resources/model/BakedModel;Ljava/util/Map;Ljava/util/Map;Ljava/util/concurrent/CompletableFuture;)V"),
            index = 2)
    private Map<?, ?> antimatter$stateMap(Map<?, ?> vanilla) {
        Map<?, ?> lazy = LazyModels.takeStateMap();
        return lazy != null ? lazy : vanilla;
    }
}
