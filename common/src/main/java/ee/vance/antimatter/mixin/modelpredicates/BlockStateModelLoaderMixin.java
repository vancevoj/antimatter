package ee.vance.antimatter.mixin.modelpredicates;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.stage.ModelPredicates;
import net.minecraft.client.resources.model.BlockStateModelLoader;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockStateModelLoader.class)
public abstract class BlockStateModelLoaderMixin {
    @WrapMethod(method = "loadAllBlockStates")
    private void antimatter$groupModels(Operation<Void> original) {
        try (var ignored = ModelPredicates.open()) {
            original.call();
        }
    }
}
