package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.early.FpsCap;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The game waits only for limits below 260. All but 260 itself is one now (FpsCap). */
@Mixin(Minecraft.class)
abstract class FpsCapMixin {
    @ModifyExpressionValue(method = "renderFrame", at = @At(value = "FIELD", target = "Lnet/minecraft/client/renderer/state/GameRenderState;framerateLimit:I", opcode = 180))
    private int antimatter$limit(int fps) {
        return FpsCap.now = fps;
    }

    @ModifyExpressionValue(method = "renderFrame", at = @At(value = "CONSTANT", args = "intValue=260", ordinal = 0))
    private int antimatter$unlimited(int cutoff) {
        return FpsCap.now > cutoff ? Integer.MAX_VALUE : cutoff;
    }
}
