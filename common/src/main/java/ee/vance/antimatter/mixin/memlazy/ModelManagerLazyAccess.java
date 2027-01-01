package ee.vance.antimatter.mixin.memlazy;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.resources.ResourceLocation;
import java.util.Map;

@Mixin(ModelManager.class)
public interface ModelManagerLazyAccess {
    @Accessor("bakedRegistry")
    Map<ResourceLocation, BakedModel> antimatter$registry();
}
