package rip.antimatter.mixin.base;

import rip.antimatter.frame.FrameTimeline;
import rip.antimatter.frame.GpuTimer;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class FrameMixin {
    @Inject(method = "runGameLoop", at = @At("HEAD"))
    private void am$frame(CallbackInfo ci) { FrameTimeline.begin((Minecraft) (Object) this);
        rip.antimatter.frame.WindowReturn.begin();
        rip.antimatter.scale.PresentPoint.start();
        rip.antimatter.frame.MouseHooks.begin((Minecraft) (Object) this);
        rip.antimatter.early.MemoryNotice.poll(); }

    @Inject(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;updateDisplay()V"))
    private void am$sent(CallbackInfo ci) {
        rip.antimatter.scale.PresentPoint.ready();
        FrameTimeline.submit();
        rip.antimatter.frame.WindowReturn.present();
        rip.antimatter.loop.Pacer.beforeSwap((Minecraft) (Object) this);
    }

    @Inject(method = "runGameLoop", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;updateDisplay()V", shift = At.Shift.AFTER))
    private void am$presented(CallbackInfo ci) {
        rip.antimatter.frame.Retirement.afterSwap();
        rip.antimatter.bench.Bench.presented();
    }

    @Inject(method = "runTick", at = @At("RETURN"))
    private void am$capes(CallbackInfo ci) {
        rip.antimatter.early.CreativeWarmup.enter((Minecraft) (Object) this);
        rip.antimatter.shading.Shortcuts.tick((Minecraft) (Object) this);
        rip.antimatter.scale.PresentPoint.tick();
        rip.antimatter.capes.TabStars.tick();
        rip.antimatter.discord.Discord.tick();
        if (rip.antimatter.frame.FrameTimeline.frameIndex() % 128 == 0) rip.antimatter.capes.PlayerCapes.prune();
    }

    @Inject(method = "shutdownMinecraftApplet", at = @At("HEAD"))
    private void am$release(CallbackInfo ci) {
        rip.antimatter.land.Land.stop();
        rip.antimatter.scale.RenderScale.close();
        rip.antimatter.frame.Retirement.close();
        GpuTimer.close();
    }

    @Inject(method = "loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V", at = @At("HEAD"))
    private void am$changeDimension(CallbackInfo ci) {
        rip.antimatter.early.CreativeWarmup.clear();
        rip.antimatter.scale.FrameGen.reset();
        rip.antimatter.land.Land.stop();
    }
}
