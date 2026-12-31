package ee.vance.antimatter.mixin.lightclient;

import ee.vance.antimatter.light.ClientLight;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A client block change waits for a light batch in flight (it may be reading this chunk). */
@Mixin(LevelChunk.class)
public abstract class LevelChunkLightMixin {
    @Shadow
    @Final
    Level level;

    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void antimatter$set(BlockPos pos, BlockState state, boolean isMoving, CallbackInfoReturnable<BlockState> cir) {
        if (this.level.isClientSide && ClientLight.inFlight()) {
            ClientLight.await();
        }
    }
}
