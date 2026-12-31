package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import ee.vance.antimatter.boot.BootHooks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.server.WorldStem;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Client side boot and world marks. */
@Mixin(Minecraft.class)
public abstract class MinecraftBootMixin {
    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;setFramerateLimit(I)V"), require = 0)
    private void antimatter$window(GameConfig config, CallbackInfo ci) {
        BootClock.mark("client.window");
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/loading/ClientModLoader;begin(Lnet/minecraft/client/Minecraft;Lnet/minecraft/server/packs/repository/PackRepository;Lnet/minecraft/server/packs/resources/ReloadableResourceManager;)V"), require = 0)
    private void antimatter$mods(GameConfig config, CallbackInfo ci) {
        BootClock.mark("client.mods");
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/loading/ClientModLoader;begin(Lnet/minecraft/client/Minecraft;Lnet/minecraft/server/packs/repository/PackRepository;Lnet/minecraft/server/packs/resources/ReloadableResourceManager;)V", shift = At.Shift.AFTER), require = 0)
    private void antimatter$modsEnd(GameConfig config, CallbackInfo ci) {
        BootClock.mark("client.mods.end");
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;initClientHooks(Lnet/minecraft/client/Minecraft;Lnet/minecraft/server/packs/resources/ReloadableResourceManager;)V"), require = 0)
    private void antimatter$hooks(GameConfig config, CallbackInfo ci) {
        BootClock.mark("client.hooks");
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/neoforged/neoforge/client/ClientHooks;initClientHooks(Lnet/minecraft/client/Minecraft;Lnet/minecraft/server/packs/resources/ReloadableResourceManager;)V", shift = At.Shift.AFTER), require = 0)
    private void antimatter$hooksEnd(GameConfig config, CallbackInfo ci) {
        BootClock.mark("client.hooks.end");
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/ReloadableResourceManager;createReload(Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Ljava/util/List;)Lnet/minecraft/server/packs/resources/ReloadInstance;"), require = 0)
    private void antimatter$reload(GameConfig config, CallbackInfo ci) {
        BootClock.mark("client.reload");
    }

    @Inject(method = "destroy", at = @At("HEAD"), require = 0)
    private void antimatter$cleanExit(CallbackInfo ci) {
        ee.vance.antimatter.boot.cache.ClassCache.cleanExit();
        ee.vance.antimatter.probe.ExitWatch.start();
    }

    // Only start the client close timeout after disconnect and screen removal have returned.
    @Inject(method = "destroy", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;close()V"), require = 0)
    private void antimatter$closingClient(CallbackInfo ci) {
        ee.vance.antimatter.probe.ExitWatch.clientClosing();
    }

    @Inject(method = "onGameLoadFinished", at = @At("HEAD"), require = 0)
    private void antimatter$loaded(CallbackInfo ci) {
        BootClock.mark("client.loadFinished");
    }

    @Inject(method = "runTick", at = @At("HEAD"), require = 0)
    private void antimatter$tick(boolean renderLevel, CallbackInfo ci) {
        BootHooks.frame((Minecraft) (Object) this);
    }

    @Inject(method = "doWorldLoad", at = @At("HEAD"), require = 0)
    private void antimatter$worldLoad(LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem, boolean newWorld, CallbackInfo ci) {
        BootClock.world("client.startServer");
    }

    @Inject(method = "doWorldLoad", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;<init>(Lnet/minecraft/server/level/progress/StoringChunkProgressListener;)V"), require = 0)
    private void antimatter$worldScreen(LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem, boolean newWorld, CallbackInfo ci) {
        BootClock.world("client.levelLoadingScreen");
    }

    @Inject(method = "doWorldLoad", at = @At("TAIL"), require = 0)
    private void antimatter$worldConnect(LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem, boolean newWorld, CallbackInfo ci) {
        BootClock.world("client.connect");
    }
}
