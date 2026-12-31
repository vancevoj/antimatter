package ee.vance.antimatter.mixin.joinexit;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A world that was just made keeps its loading screen half a second longer than it needs to. */
@Mixin(LevelLoadTracker.class)
abstract class LoadDelayMixin {
    @ModifyExpressionValue(method = "isLevelReady", at = @At(value = "FIELD", target = "Lnet/minecraft/client/multiplayer/LevelLoadTracker;closeDelayMs:J", opcode = Opcodes.GETFIELD))
    private long antimatter$delay(long delay) {
        return Feature.JOIN_EXIT.on() ? 0 : delay;
    }
}
