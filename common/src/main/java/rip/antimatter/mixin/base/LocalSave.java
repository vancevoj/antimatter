package rip.antimatter.mixin.base;

import rip.antimatter.hud.Autosave;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WorldServer.class)
abstract class LocalSave {
    @Inject(method = "saveAllChunks", at = @At("HEAD"))
    private void am$begin(CallbackInfo ci) { Autosave.begin(); }

    @Inject(method = "saveAllChunks", at = @At("RETURN"))
    private void am$end(CallbackInfo ci) { Autosave.end(); }
}
