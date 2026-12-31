package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.plain.PlainHooks;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.world.level.chunk.LevelChunk;
import net.neoforged.neoforge.event.level.ChunkEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientChunkCache.class)
abstract class ClientChunksMixin {
    @Inject(method = "replaceWithPacketData", at = @At("RETURN"))
    private void antimatter$loaded(CallbackInfoReturnable<LevelChunk> ci) {
        if (ci.getReturnValue() != null) PlainHooks.post(new ChunkEvent.Load(ci.getReturnValue()));
    }
}
