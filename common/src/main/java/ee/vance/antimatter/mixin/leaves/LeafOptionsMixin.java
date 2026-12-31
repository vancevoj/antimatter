package ee.vance.antimatter.mixin.leaves;

import ee.vance.antimatter.terrain.LeafCulling;
import net.minecraft.client.Options;
import net.minecraft.client.renderer.state.OptionsRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Falling blocks and blocks a piston moves ask what the frame took from the settings. */
@Mixin(Options.class)
abstract class LeafOptionsMixin {
    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void antimatter$seeThrough(OptionsRenderState state, CallbackInfo ci) {
        state.cutoutLeaves = LeafCulling.seeThrough(state.cutoutLeaves);
    }
}
