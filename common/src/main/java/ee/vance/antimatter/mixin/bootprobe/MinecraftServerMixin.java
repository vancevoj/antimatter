package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.level.storage.ServerLevelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Server start steps on the world timeline. */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerMixin {
    @Inject(method = "loadLevel", at = @At("HEAD"), require = 0)
    private void antimatter$loadLevel(CallbackInfo ci) {
        BootClock.world("server.loadLevel");
    }

    @Inject(method = "createLevels", at = @At("HEAD"), require = 0)
    private void antimatter$createLevels(ChunkProgressListener l, CallbackInfo ci) {
        BootClock.world("server.createLevels");
    }

    @Inject(method = "createLevels", at = @At("RETURN"), require = 0)
    private void antimatter$createLevelsEnd(ChunkProgressListener l, CallbackInfo ci) {
        BootClock.world("server.createLevels.end");
    }

    @Inject(method = "setInitialSpawn", at = @At("HEAD"), require = 0)
    private static void antimatter$spawn(ServerLevel level, ServerLevelData data, boolean chest, boolean debug, CallbackInfo ci) {
        BootClock.world("server.initialSpawn");
    }

    @Inject(method = "setInitialSpawn", at = @At("RETURN"), require = 0)
    private static void antimatter$spawnEnd(ServerLevel level, ServerLevelData data, boolean chest, boolean debug, CallbackInfo ci) {
        BootClock.world("server.initialSpawn.end");
    }

    @Inject(method = "prepareLevels", at = @At("HEAD"), require = 0)
    private void antimatter$prepare(ChunkProgressListener l, CallbackInfo ci) {
        BootClock.world("server.prepareLevels");
    }

    @Inject(method = "prepareLevels", at = @At("RETURN"), require = 0)
    private void antimatter$prepareEnd(ChunkProgressListener l, CallbackInfo ci) {
        BootClock.world("server.prepareLevels.end");
    }

    @Inject(method = "stopServer", at = @At("HEAD"), require = 0)
    private void antimatter$stop(CallbackInfo ci) {
        ee.vance.antimatter.join.JoinMarks.mark("server.stop");
    }

    @Inject(method = "stopServer", at = @At("RETURN"), require = 0)
    private void antimatter$stopEnd(CallbackInfo ci) {
        ee.vance.antimatter.join.JoinMarks.mark("server.stop.end");
    }

    @Inject(method = "saveAllChunks", at = @At("HEAD"), require = 0)
    private void antimatter$save(boolean quiet, boolean flush, boolean forced, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (!((MinecraftServer) (Object) this).isRunning()) {
            ee.vance.antimatter.join.JoinMarks.mark("server.saveChunks");
        }
    }

    @Inject(method = "saveAllChunks", at = @At("RETURN"), require = 0)
    private void antimatter$saveEnd(boolean quiet, boolean flush, boolean forced, org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> cir) {
        if (!((MinecraftServer) (Object) this).isRunning()) {
            ee.vance.antimatter.join.JoinMarks.mark("server.saveChunks.end");
        }
    }
}
