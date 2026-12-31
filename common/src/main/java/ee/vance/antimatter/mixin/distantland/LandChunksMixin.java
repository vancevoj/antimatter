package ee.vance.antimatter.mixin.distantland;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.Land;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Distant land hears of chunks that come, change and go. */
@Mixin(ClientLevel.class)
abstract class LandChunksMixin {
    @Inject(method = "onChunkLoaded", at = @At("RETURN"))
    private void antimatter$arrived(ChunkPos pos, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) Land.arrived(pos.x(), pos.z());
    }

    @Inject(method = "unload", at = @At("HEAD"))
    private void antimatter$gone(LevelChunk chunk, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) Land.gone(chunk);
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void antimatter$changed(BlockPos pos, BlockState old, BlockState now, int flags, CallbackInfo ci) {
        if (old != now && Feature.DISTANT_LAND.on()) Land.touched(pos.getX() >> 4, pos.getZ() >> 4);
    }
}
