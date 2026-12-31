package ee.vance.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.Window;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuBackend;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.GpuSurface;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import ee.vance.antimatter.start.Start;
import ee.vance.antimatter.start.StartHand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** The window with the title is open before the game: it takes over that window, its device and its surface, and shows our picture until its own is there. */
@Mixin(Minecraft.class)
abstract class MinecraftStartMixin {
    @Shadow @Final public GameRenderer gameRenderer;

    @ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/PreferredGraphicsApi;getBackendsToTry()[Lcom/mojang/renderpearl/api/device/GpuBackend;"))
    private GpuBackend[] antimatter$backends(GpuBackend[] own) {
        return Start.backends(own);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuBackend;createDevice(Ljava/lang/String;ILcom/mojang/renderpearl/api/device/GpuDebugOptions;)Lcom/mojang/renderpearl/api/device/GpuDevice;"))
    private GpuDevice antimatter$device(GpuBackend backend, String name, int version, GpuDebugOptions options, Operation<GpuDevice> own) {
        return Start.device(backend, () -> own.call(backend, name, version, options));
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createSurface(JLjava/util/function/BooleanSupplier;Z)Lcom/mojang/renderpearl/api/device/GpuSurface;"))
    private GpuSurface antimatter$surface(GpuDevice device, long window, BooleanSupplier minimized, boolean dxgi, Operation<GpuSurface> own) {
        return Start.surface(window, dxgi, () -> own.call(device, window, minimized, dxgi));
    }

    /** The long preparation in between, step by step. */
    @Inject(method = "<init>", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/server/Services;create(Lcom/mojang/authlib/services/MinecraftServicesDiscoveryService;Ljava/io/File;)Lnet/minecraft/server/Services;"),
            @At(value = "NEW", target = "net/minecraft/client/Options"),
            @At(value = "NEW", target = "net/minecraft/client/tutorial/Tutorial"),
            @At(value = "NEW", target = "com/mojang/blaze3d/platform/MonitorManager"),
            @At(value = "NEW", target = "com/mojang/blaze3d/platform/Window"),
            @At(value = "NEW", target = "com/mojang/blaze3d/platform/SDLEventHandler"),
            @At(value = "NEW", target = "net/minecraft/client/MouseHandler"),
            @At(value = "NEW", target = "net/minecraft/server/packs/resources/ReloadableResourceManager"),
            @At(value = "NEW", target = "net/minecraft/client/resources/language/LanguageManager"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/ShaderManager"),
            @At(value = "NEW", target = "net/minecraft/client/sounds/SoundManager"),
            @At(value = "NEW", target = "net/minecraft/client/resources/model/sprite/AtlasManager"),
            @At(value = "NEW", target = "net/minecraft/client/gui/font/FontManager"),
            @At(value = "NEW", target = "net/minecraft/client/resources/model/ModelManager"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/MapRenderer"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/entity/EntityRenderDispatcher"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher"),
            @At(value = "NEW", target = "net/minecraft/client/particle/ParticleResources"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/GameRenderer"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/LevelRenderer"),
            @At(value = "NEW", target = "net/minecraft/client/renderer/GpuWarnlistManager"),
            @At(value = "NEW", target = "net/minecraft/client/gui/Gui"),
            @At(value = "NEW", target = "net/minecraft/client/gui/screens/LoadingOverlay"),
            @At(value = "NEW", target = "net/minecraft/network/PacketProcessor"),
            @At(value = "INVOKE", target = "Lcom/mojang/realmsclient/client/RealmsClient;getOrCreate(Lnet/minecraft/client/Minecraft;)Lcom/mojang/realmsclient/client/RealmsClient;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;loadCriticalShaders()V"),
            @At(value = "NEW", target = "net/minecraft/client/telemetry/ClientTelemetryManager"),
            @At(value = "NEW", target = "net/minecraft/client/GameNarrator"),
            @At(value = "NEW", target = "com/mojang/blaze3d/systems/TimerQuery"),
            @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/repository/PackRepository;openAllSelected()Ljava/util/List;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;showWindow()V")})
    private static void antimatter$pump(CallbackInfo ci) {
        if (Start.on()) StartHand.pump();
    }

    /**
     * Once the game has made its picture, everything else it makes gets that size, and the end of its preparation too: there it looks whether the
     * window still has it, and if not takes the resolution for unsupported, changes the window and opens an error message. The player may have
     * pressed F11 since. The first frame of the game asks the window again and gives everything its new size.
     */
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;getWidth()I"))
    private int antimatter$width(Window w, Operation<Integer> own) {
        return gameRenderer != null && StartHand.adopted(w) ? gameRenderer.mainRenderTarget().width : own.call(w);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;getHeight()I"))
    private int antimatter$height(Window w, Operation<Integer> own) {
        return gameRenderer != null && StartHand.adopted(w) ? gameRenderer.mainRenderTarget().height : own.call(w);
    }

    /** The first round of the game sets up a great deal at once, before it comes to its frame. */
    @Inject(method = "runTick", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runAllTasks()V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;tick()V"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/sounds/SoundManager;updateSource(Lnet/minecraft/client/Camera;)V")})
    private void antimatter$round(boolean advance, CallbackInfo ci) {
        if (Start.on()) StartHand.pump();
    }

    @Inject(method = "renderFrame", at = @At("HEAD"), cancellable = true)
    private void antimatter$frame(boolean advance, CallbackInfo ci) {
        if (StartHand.frame((Minecraft) (Object) this)) ci.cancel();
    }

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;blitFromTexture(Lcom/mojang/renderpearl/api/commands/CommandEncoder;Lcom/mojang/renderpearl/api/textures/GpuTextureView;)V"))
    private void antimatter$fade(GpuSurface surface, CommandEncoder encoder, GpuTextureView picture, Operation<Void> own) {
        StartHand.fade((Minecraft) (Object) this, picture);
        own.call(surface, encoder, picture);
    }
}
