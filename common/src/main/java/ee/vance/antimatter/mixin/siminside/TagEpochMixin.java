package ee.vance.antimatter.mixin.siminside;

import ee.vance.antimatter.sim.SectionMask;
import net.minecraft.core.MappedRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.sectionMask: tags changed (a data pack was loaded, a world joined), so sections are counted again. */
@Mixin(MappedRegistry.class)
public abstract class TagEpochMixin {
    @Inject(method = "refreshTagsInHolders", at = @At("RETURN"))
    private void am$tags(CallbackInfo ci) {
        SectionMask.epoch++;
    }
}
