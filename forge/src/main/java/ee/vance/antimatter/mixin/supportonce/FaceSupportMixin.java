package ee.vance.antimatter.mixin.supportonce;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.boot.stage.ShapeOnce;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase$Cache")
public abstract class FaceSupportMixin {
    @Shadow @Final private boolean[] faceSturdy;
    @Unique private static final SupportType[] antimatter$noTypes = new SupportType[0];

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/SupportType;values()[Lnet/minecraft/world/level/block/SupportType;"))
    private SupportType[] antimatter$types(Operation<SupportType[]> original, @Local(argsOnly = true) BlockState state) {
        return ShapeOnce.reuseRemaining(state, faceSturdy) ? antimatter$noTypes : original.call();
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;getCollisionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/phys/shapes/VoxelShape;"))
    private net.minecraft.world.phys.shapes.VoxelShape antimatter$tested(BlockState state, net.minecraft.world.level.BlockGetter level, net.minecraft.core.BlockPos pos, Operation<net.minecraft.world.phys.shapes.VoxelShape> original) {
        ShapeOnce.completed(state, faceSturdy);
        return original.call(state, level, pos);
    }
}
