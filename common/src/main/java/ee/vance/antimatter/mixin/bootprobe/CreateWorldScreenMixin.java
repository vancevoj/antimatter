package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreateWorldScreen.class)
public abstract class CreateWorldScreenMixin {
    @Inject(method = "openFresh", at = @At("HEAD"), require = 0)
    private static void antimatter$openFresh(Minecraft mc, Screen last, CallbackInfo ci) {
        BootClock.worldBegin("open create world screen");
    }

    @Inject(method = "openFresh", at = @At("TAIL"), require = 0)
    private static void antimatter$openFreshEnd(Minecraft mc, Screen last, CallbackInfo ci) {
        BootClock.world("createScreen.shown");
    }

    @Inject(method = "onCreate", at = @At("HEAD"), require = 0)
    private void antimatter$create(CallbackInfo ci) {
        ee.vance.antimatter.join.JoinProbe.beginLevel("create world");
    }
}
