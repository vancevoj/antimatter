package ee.vance.antimatter.mixin.ambient;

import ee.vance.antimatter.ambient.AmbientBiomes;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Which loaded chunks hold a biome with ambient particles (checked on arrival, biome replacement and drop). */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheAmbientMixin {
    @Shadow
    @Final
    ClientLevel level;

    @Shadow
    public abstract LevelChunk getChunk(int x, int z, ChunkStatus status, boolean require);

    @Inject(method = "replaceWithPacketData", at = @At("RETURN"))
    private void antimatter$scanLoaded(CallbackInfoReturnable<LevelChunk> cir) {
        AmbientBiomes.scan(level, cir.getReturnValue());
    }

    @Inject(method = "replaceBiomes", at = @At("RETURN"))
    private void antimatter$scanBiomes(int x, int z, FriendlyByteBuf buffer, CallbackInfo ci) {
        AmbientBiomes.scan(level, getChunk(x, z, ChunkStatus.FULL, false));
    }

    @Inject(method = "drop", at = @At("HEAD"))
    private void antimatter$dropped(int x, int z, CallbackInfo ci) {
        AmbientBiomes.drop(level, new ChunkPos(x, z));
    }
}
