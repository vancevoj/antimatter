package ee.vance.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder;
import ee.vance.antimatter.core.Log;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * The game ends itself when the graphics card has not answered for six seconds. Linux and Windows both reset a stuck card,
 * Linux after about eight to ten seconds, and then a program that did nothing wrong goes on where it was. So the game
 * waits for the answer: either the card is back, or the driver says that it was this game's work that got stuck.
 */
@Mixin(VulkanCommandEncoder.class)
abstract class PatientWaitMixin {
    @Unique private static final int antimatter$SECONDS = 14;

    @WrapOperation(method = "submit", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/backend/vulkan/VulkanCommandEncoder;awaitSubmitCompletion(JJ)Z", ordinal = 1))
    private boolean antimatter$longer(VulkanCommandEncoder self, long index, long nanos, Operation<Boolean> original) {
        if (original.call(self, index, nanos)) return true;
        Log.warn("The graphics card has not answered for 6 seconds. Waiting for the system to reset it before giving up; another program may have stopped it");
        for (int i = 1; i <= antimatter$SECONDS; i++) {
            if (original.call(self, index, 1_000_000_000L)) {
                Log.warn("The graphics card answers again after " + (6 + i) + " seconds. Nothing of this game was lost, so it goes on");
                return true;
            }
        }
        return false;
    }
}
