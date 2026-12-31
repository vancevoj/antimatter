package ee.vance.antimatter.mixin.skycolor;

import ee.vance.antimatter.fx.SkyColor;
import net.minecraft.client.multiplayer.ClientChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every client chunk cache change that can change a biome lookup drops the kept sky and fog colours. */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheSkyMixin {
    @Inject(method = "replaceWithPacketData", at = @At("HEAD"))
    private void antimatter$skyChunk(CallbackInfoReturnable<?> ci) {
        SkyColor.chunksChanged();
    }

    @Inject(method = {"drop", "replaceBiomes", "updateViewCenter", "updateViewRadius"}, at = @At("HEAD"))
    private void antimatter$skyChunks(CallbackInfo ci) {
        SkyColor.chunksChanged();
    }
}
