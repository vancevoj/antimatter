package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.Company;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The shadow below an entity asks the ground for its shape: a block of another mod with an answer of its own is only asked on the game thread. */
@Mixin(EntityRenderer.class)
abstract class ShadowGuestMixin {
    @WrapOperation(method = "extractShadowPiece", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isCollisionShapeFullBlock(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"))
    private boolean antimatter$whose(BlockState block, BlockGetter at, BlockPos pos, Operation<Boolean> game) {
        if (block.getBlock().hasDynamicShape()) Company.block(block);
        return game.call(block, at, pos);
    }

    @WrapOperation(method = "extractShadowPiece", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape antimatter$whoseShape(BlockState block, BlockGetter at, BlockPos pos, Operation<VoxelShape> game) {
        Company.block(block);
        return game.call(block, at, pos);
    }
}
