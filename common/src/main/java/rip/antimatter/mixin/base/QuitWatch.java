package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.probe.ExitWatch;

@Mixin(Minecraft.class)
abstract class QuitWatch {
    @Inject(method="shutdownMinecraftApplet",at=@At("HEAD"))
    private void am$watch(CallbackInfo ci) { ExitWatch.start(); }

    @Inject(method="shutdownMinecraftApplet",at=@At(value="INVOKE", target="Lnet/minecraft/client/audio/SoundHandler;unloadSounds()V"))
    private void am$closing(CallbackInfo ci) { ExitWatch.clientClosing(); }

    @Inject(method="shutdownMinecraftApplet",at=@At(value="INVOKE",target="Ljava/lang/System;exit(I)V",remap=false))
    private void am$plain(CallbackInfo ci) { ExitWatch.plainQuit(); }
}
