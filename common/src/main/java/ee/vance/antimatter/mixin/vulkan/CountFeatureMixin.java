package ee.vance.antimatter.mixin.vulkan;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.renderpearl.backend.vulkan.VulkanFeatureSets;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import ee.vance.antimatter.modern.CountedDraws;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;
import java.util.Set;

/** One more thing to ask of the graphics card, if it can: draws that read their count from memory (CountedDraws). */
@Mixin(VulkanFeatureSets.class)
abstract class CountFeatureMixin {
    @ModifyReturnValue(method = "optionalFeatureSets", at = @At("RETURN"))
    private static Set<FeatureSet> antimatter$counts(Set<FeatureSet> all) {
        Set<FeatureSet> more = new HashSet<>(all);
        more.add(CountedDraws.FEATURE);
        return more;
    }
}
