package ee.vance.antimatter.mixin.memlazy;

import net.minecraft.client.resources.model.ModelBakery;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.client.resources.model.UnbakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(ModelBakery.class)
public interface ModelBakeryLazyAccess {
    @Accessor("topLevelModels")
    Map<ModelResourceLocation, UnbakedModel> antimatter$topLevel();

    @Accessor("bakedCache")
    Map<Object, net.minecraft.client.resources.model.BakedModel> antimatter$bakedCache();

    @Accessor("bakedCache")
    @org.spongepowered.asm.mixin.Mutable
    void antimatter$setBakedCache(Map<Object, net.minecraft.client.resources.model.BakedModel> cache);

    @Accessor("unbakedCache")
    Map<net.minecraft.resources.ResourceLocation, UnbakedModel> antimatter$unbaked();
}
