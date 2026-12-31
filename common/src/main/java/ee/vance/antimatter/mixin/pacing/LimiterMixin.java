package ee.vance.antimatter.mixin.pacing;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.frame.Metronome;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
abstract class LimiterMixin {
    @Shadow public ClientLevel level;

    @WrapOperation(method = "renderFrame", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/FramerateLimiter;limitDisplayFPS(I)V"))
    private void antimatter$limit(int fps, Operation<Void> original) {
        // Only in a world: in the menus the first load does its work inside the game's own wait (boot/FirstLoad).
        if (level == null || !Feature.METRONOME.on() || !Metronome.limit(fps)) original.call(fps);
    }
}
