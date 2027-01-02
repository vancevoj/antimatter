package rip.antimatter.mixin.base;

import rip.antimatter.hud.Autosave;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IntegratedServer.class)
abstract class LocalSave {
    @Inject(method = "saveAllWorlds", at = @At("HEAD"))
    private void am$begin(boolean silent, CallbackInfo ci) { Autosave.begin(); }

    @Inject(method = "saveAllWorlds", at = @At("RETURN"))
    private void am$end(boolean silent, CallbackInfo ci) { Autosave.end(); }
}
