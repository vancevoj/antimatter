package ee.vance.antimatter.mixin.joinexit;

import ee.vance.antimatter.join.JoinExit;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fast exit from "Loading terrain": checked at the start of every frame. */
@Mixin(Minecraft.class)
public abstract class MinecraftExitMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void antimatter$exit(boolean renderLevel, CallbackInfo ci) {
        JoinExit.frame((Minecraft) (Object) this);
    }
}
