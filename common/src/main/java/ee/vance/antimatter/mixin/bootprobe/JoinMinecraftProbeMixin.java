package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Join probe: first world frame, loading screen closing, leaving a world. */
@Mixin(Minecraft.class)
public abstract class JoinMinecraftProbeMixin {
    @Shadow
    public ClientLevel level;

    @Inject(method = "runTick", at = @At("TAIL"), require = 0)
    private void antimatter$frameEnd(boolean renderLevel, CallbackInfo ci) {
        JoinProbe.frameEnd((Minecraft) (Object) this);
    }

    @Inject(method = "setScreen", at = @At("HEAD"), require = 0)
    private void antimatter$screen(Screen next, CallbackInfo ci) {
        JoinProbe.screenChange((Minecraft) (Object) this, next);
        if (next instanceof TitleScreen) {
            JoinProbe.titleShown();
        }
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("HEAD"), require = 0)
    private void antimatter$disconnect(Screen next, boolean keepPacks, CallbackInfo ci) {
        if (this.level != null) {
            JoinProbe.leaving();
        }
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;onDisconnected()V"), require = 0)
    private void antimatter$serverDown(Screen next, boolean keepPacks, CallbackInfo ci) {
        JoinProbe.leaveMark("client.serverDown");
    }

    @Inject(method = "disconnect(Lnet/minecraft/client/gui/screens/Screen;Z)V", at = @At("RETURN"), require = 0)
    private void antimatter$disconnected(Screen next, boolean keepPacks, CallbackInfo ci) {
        JoinProbe.leaveMark("client.disconnected");
    }
}
