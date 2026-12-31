package ee.vance.antimatter.mixin.unloadyield;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.join.UnloadProgress;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A shutdown pass can use the entire 1 ms task window before the server reaches waitUntilNextTick. */
@Mixin(MinecraftServer.class)
public abstract class ServerUnloadMixin {
    @Inject(method = "stopServer", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/server/MinecraftServer;waitUntilNextTick()V", shift = At.Shift.AFTER))
    private void antimatter$pollAfterYield(CallbackInfo ci) {
        MinecraftServer server = (MinecraftServer) (Object) this;
        if (!server.isSameThread() || !Feature.QUIT_UNLOAD.on()) return;
        for (ServerLevel level : server.getAllLevels()) {
            ServerChunkCache chunks;
            try {
                if (level == null) continue;
                chunks = level.getChunkSource();
                if (!(chunks.chunkMap instanceof UnloadProgress progress) || !progress.antimatter$takeYield()) continue;
            } catch (Throwable failure) {
                Guard.fail(Feature.QUIT_UNLOAD, failure);
                return;
            }
            // Outside the unload iteration, after vanilla's own polls. Preserve normal chunk task exceptions.
            chunks.pollTask();
        }
    }
}
