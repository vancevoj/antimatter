package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.modern.Company;
import net.minecraft.client.renderer.block.BlockModelResolver;
import net.minecraft.client.renderer.block.model.BlockModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The model of a block somebody carries, when it is another mod's, is only asked on the game thread. */
@Mixin(BlockModelResolver.class)
abstract class BlockGuestMixin {
    @ModifyExpressionValue(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/BlockModelSet;get(Lnet/minecraft/world/level/block/state/BlockState;)Lnet/minecraft/client/renderer/block/model/BlockModel;"))
    private BlockModel antimatter$whose(BlockModel model) {
        Company.model(model);
        return model;
    }
}
