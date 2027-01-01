package ee.vance.antimatter.mixin.chunkpace;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.chunks.ChunkPace;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** chunks.pace: the light of chunks that came together, over several frames as well. */
@Mixin(ClientLevel.class)
abstract class LightPaceMixin {
    @ModifyExpressionValue(method = "pollLightUpdates", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(II)I"))
    private int antimatter$share(int own, @Local(ordinal = 0) int waiting) {
        return ChunkPace.lights(waiting, own);
    }
}
