package ee.vance.antimatter.mixin.seclists;

import ee.vance.antimatter.modern.Ready;
import net.minecraft.client.multiplayer.ClientChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A chunk of the client came or went, or the part of the world it keeps moved. */
@Mixin(ClientChunkCache.class)
abstract class ChunksChangedMixin {
    @Inject(method = "replaceWithPacketData", at = @At("RETURN"))
    private void antimatter$came(CallbackInfoReturnable<?> ci) {
        Ready.change();
    }

    @Inject(method = {"drop(Lnet/minecraft/world/level/ChunkPos;)V", "updateViewCenter", "updateViewRadius"}, at = @At("RETURN"))
    private void antimatter$went(CallbackInfo ci) {
        Ready.change();
    }
}
