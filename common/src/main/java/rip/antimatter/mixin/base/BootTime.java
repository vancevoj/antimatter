package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.Timeline;

@Mixin(Minecraft.class)
abstract class BootTime {
    @Inject(method="startGame",at=@At("HEAD"))
    private void am$init(CallbackInfo ci) { Timeline.mark("Client setup"); }
    @Inject(method="startGame",at=@At("RETURN"))
    private void am$loaded(CallbackInfo ci) { Timeline.mark("Client ready"); }
    @Inject(method="refreshResources",at=@At("HEAD"))
    private void am$resources(CallbackInfo ci) { Timeline.mark("Reading resources"); }
    @Inject(method="refreshResources",at=@At("RETURN"))
    private void am$textures(CallbackInfo ci) { Timeline.mark("Resources ready"); }
    @Inject(method="launchIntegratedServer",at=@At("HEAD"))
    private void am$joining(CallbackInfo ci) { Timeline.mark("Opening world"); }
    @Inject(method="loadWorld(Lnet/minecraft/client/multiplayer/WorldClient;Ljava/lang/String;)V",at=@At("RETURN"))
    private void am$world(net.minecraft.client.multiplayer.WorldClient world,String label,CallbackInfo ci) {
        if (world != null) Timeline.mark("World ready");
    }
}
