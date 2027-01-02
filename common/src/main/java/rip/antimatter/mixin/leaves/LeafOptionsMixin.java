package rip.antimatter.mixin.leaves;

import rip.antimatter.terrain.LeafCulling;
import net.minecraft.client.renderer.state.OptionsRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Falling blocks and blocks a piston moves ask what the frame took from the settings. */
@Mixin(net.minecraft.client.renderer.GameRenderer.class)
abstract class LeafOptionsMixin {
    @Inject(method = "extractOptions", at = @At("RETURN"))
    private void antimatter$seeThrough(CallbackInfo ci) {
        OptionsRenderState state = ((net.minecraft.client.renderer.GameRenderer) (Object) this).gameRenderState().optionsRenderState;
        state.cutoutLeaves = LeafCulling.seeThrough(state.cutoutLeaves);
    }
}
