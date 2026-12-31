package ee.vance.antimatter.mixin.lane;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.SDLEventHandler;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.device.GpuSurface;
import ee.vance.antimatter.lane.Lane;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.resources.model.sprite.AtlasManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The game's own renderFrame, for a frame in two halves: everything from the image of the window to showing it is left
 * out here, because the drawing thread does it; in the place of the drawing stands the hand-over. What changes the world
 * or the resources waits for the running picture first.
 */
@Mixin(value = Minecraft.class, priority = 500)
public abstract class MinecraftLaneMixin {
    @Shadow @Final private SDLEventHandler sdlEventHandler;

    @Inject(method = "renderFrame", at = @At("HEAD"))
    private void antimatter$halves(boolean advance, CallbackInfo ci) {
        Lane.begin((Minecraft) (Object) this, advance);
    }

    /** At the start "no" lets the game go on, before the copy to the window and before showing it "no" leaves them out. */
    @ModifyExpressionValue(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;isAcquired()Z"))
    private boolean antimatter$acquired(boolean acquired) {
        return acquired && !Lane.parted();
    }

    @ModifyExpressionValue(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;isSuboptimal()Z"))
    private boolean antimatter$fits(boolean suboptimal) {
        return suboptimal && !Lane.parted();
    }

    @WrapWithCondition(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateFullscreenIfChanged()V"))
    private boolean antimatter$window(Window w) {
        return !Lane.parted();
    }

    @WrapWithCondition(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuSurface;acquireNextTexture()V"))
    private boolean antimatter$image(GpuSurface s) {
        return !Lane.parted();
    }

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render()V"))
    private void antimatter$hand(GameRenderer r, Operation<Void> original) {
        if (Lane.parted()) Lane.hand((Minecraft) (Object) this);
        else original.call(r);
    }

    /** Asked for in the line that sends the frame: nothing is written with it here. */
    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createCommandEncoder()Lcom/mojang/renderpearl/api/commands/CommandEncoder;"))
    private CommandEncoder antimatter$encoder(GpuDevice d, Operation<CommandEncoder> original) {
        return Lane.unasked(() -> original.call(d));
    }

    @WrapWithCondition(method = "renderFrame", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;submit()V"))
    private boolean antimatter$submit(CommandEncoder e) {
        return !Lane.parted();
    }

    @WrapWithCondition(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/DynamicGpuData;reset()V"))
    private boolean antimatter$data(DynamicGpuData d) {
        return !Lane.parted();
    }

    @WrapWithCondition(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;endFrame()V"))
    private boolean antimatter$end(LevelRenderer r) {
        return !Lane.parted();
    }

    @Inject(method = "runTick", at = @At(value = "INVOKE", ordinal = 1, target = "Lcom/mojang/blaze3d/platform/Window;setErrorSection(Ljava/lang/String;)V"))
    private void antimatter$pace(boolean advance, CallbackInfo ci) {
        if (Lane.pace()) RenderSystem.pollEvents(sdlEventHandler);
    }

    /** Moving textures are made on the graphics card, before the next picture. */
    @WrapOperation(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/resources/model/sprite/AtlasManager;tick()V"))
    private void antimatter$textures(AtlasManager m, Operation<Void> original) {
        Lane.first(() -> original.call(m));
    }

    @Inject(method = "updateLevelInEngines(Lnet/minecraft/client/multiplayer/ClientLevel;Z)V", at = @At("HEAD"))
    private void antimatter$otherWorld(ClientLevel level, boolean stopSound, CallbackInfo ci) {
        Lane.alone((Minecraft) (Object) this);
    }

    @Inject(method = {"close", "destroy"}, at = @At("HEAD"))
    private void antimatter$quit(CallbackInfo ci) {
        Lane.join();
    }

    @Inject(method = "reloadResourcePacks(ZLnet/minecraft/client/GameLoadCookie;)Ljava/util/concurrent/CompletableFuture;", at = @At("HEAD"))
    private void antimatter$reload(CallbackInfoReturnable<?> ci) {
        Lane.join();
    }
}
