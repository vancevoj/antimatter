package ee.vance.antimatter.mixin.lightclient;

import ee.vance.antimatter.light.ClientLight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The client's chunks (light.engine.client): registers the level's light engine, makes chunk data, drops and view
 * changes wait for a light batch in flight, and collects the remesh notices of a batch published on the worker.
 */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheLightMixin {
    @Shadow
    @Final
    private LevelLightEngine lightEngine;

    @Inject(method = "<init>", at = @At("TAIL"))
    private void antimatter$register(ClientLevel level, int viewDistance, CallbackInfo ci) {
        ClientLight.register(this.lightEngine, (x, y, z, main) ->
                ((LevelRendererLightAccess) Minecraft.getInstance().levelExtractor).antimatter$setSectionDirty(x, y, z, main));
    }

    @Inject(method = {"drop", "updateViewCenter", "updateViewRadius"}, at = @At("HEAD"))
    private void antimatter$change(CallbackInfo ci) {
        ClientLight.await();
    }

    @Inject(method = "replaceWithPacketData", at = @At("HEAD"))
    private void antimatter$data(CallbackInfoReturnable<LevelChunk> cir) {
        ClientLight.await();
    }

    @Inject(method = "onLightUpdate", at = @At("HEAD"), cancellable = true)
    private void antimatter$notice(LightLayer layer, SectionPos pos, CallbackInfo ci) {
        if (ClientLight.onWorker()) {
            ClientLight.notice(pos);
            ci.cancel();
        }
    }
}
