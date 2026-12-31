package ee.vance.antimatter.mixin.clienttick;

import ee.vance.antimatter.modern.IdleBlocks;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity")
abstract class IdleBlocksMixin {
    @Shadow @Final private BlockEntity blockEntity;

    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void antimatter$rest(CallbackInfo ci) {
        Level level = blockEntity.getLevel();
        if (level != null && level.isClientSide() && IdleBlocks.rests(blockEntity)) ci.cancel();
    }
}
