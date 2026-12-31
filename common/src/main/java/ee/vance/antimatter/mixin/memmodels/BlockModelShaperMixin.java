package ee.vance.antimatter.mixin.memmodels;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.ModelShare;
import net.minecraft.client.renderer.block.BlockModelShaper;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;

/** Model variant strings made while loading are shared (ModelShare.variant). */
@Mixin(BlockModelShaper.class)
public abstract class BlockModelShaperMixin {
    @Inject(method = "statePropertiesToString", at = @At("RETURN"), cancellable = true)
    private static void antimatter$shareVariant(Map<Property<?>, Comparable<?>> values, CallbackInfoReturnable<String> cir) {
        if (!Feature.MEM_MODELS.on()) {
            return;
        }
        try {
            String s = cir.getReturnValue();
            String c = ModelShare.variant(s);
            if (c != s) {
                cir.setReturnValue(c);
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_MODELS, t);
        }
    }
}
