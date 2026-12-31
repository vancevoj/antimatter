package ee.vance.antimatter.mixin.simsave;

import ee.vance.antimatter.sim.EagerSave;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** sim.eagerSave: the save every five minutes puts its chunks into the list that is worked off over the next ticks. */
@Mixin(MinecraftServer.class)
public abstract class AutosaveMixin {
    @Inject(method = "autoSave", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;saveEverything(ZZZ)Z"))
    private void am$begin(CallbackInfo ci) {
        EagerSave.autosave = ((MinecraftServer) (Object) this).getPlayerCount() > 0;
    }

    @Inject(method = "autoSave", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;saveEverything(ZZZ)Z", shift = At.Shift.AFTER))
    private void am$end(CallbackInfo ci) {
        EagerSave.autosave = false;
    }

    /** Also when a save threw: only the save of autoSave itself is ever spread. */
    @Inject(method = "tickServer", at = @At("HEAD"))
    private void am$tick(BooleanSupplier haveTime, CallbackInfo ci) {
        EagerSave.autosave = false;
    }
}
