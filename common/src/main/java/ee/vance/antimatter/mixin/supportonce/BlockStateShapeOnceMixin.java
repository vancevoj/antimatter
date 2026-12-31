package ee.vance.antimatter.mixin.supportonce;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.stage.ShapeOnce;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * {@code boot.shapeOnce}: inside a state's cache building, its support shape (asked 18 times, once per side and
 * support type) goes to the block once. Only the support shape call is wrapped: the shape and collision shape calls
 * of {@code BlockStateBase} run on every raycast and collision query of the game, where a wrapper allocated on each
 * call (0.8 MB/s on the server thread of a weak computer in flight) to serve a window that is open only while caches
 * build. The
 * support shape call is all but unused outside cache building.
 */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateShapeOnceMixin {
    @Inject(method = "initCache", at = @At("HEAD"))
    private void antimatter$shapeOnceBegin(CallbackInfo ci) {
        ShapeOnce.begin((BlockState) (Object) this);
    }

    @Inject(method = "initCache", at = @At("RETURN"))
    private void antimatter$shapeOnceEnd(CallbackInfo ci) {
        ShapeOnce.end();
    }

    @WrapOperation(method = "getBlockSupportShape",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;getBlockSupportShape(Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private VoxelShape antimatter$supportOnce(Block block, BlockState state, BlockGetter level, BlockPos pos, Operation<VoxelShape> original) {
        return ShapeOnce.support(state, level, pos, original, block);
    }
}
