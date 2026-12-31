package ee.vance.antimatter.mixin.lane;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.lane.Lane;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * After every frame NeoForge looks whether a mod left one of its pipeline modifiers behind. That belongs to the drawing thread: the game thread waited
 * here for the whole picture, in every frame. The drawing thread only runs without other mods, and nobody else sets one.
 */
@Mixin(RenderSystem.class)
abstract class ModifiersLaneMixin {
    @Inject(method = "ensurePipelineModifiersEmpty", at = @At("HEAD"), cancellable = true, remap = false)
    private static void antimatter$later(CallbackInfo ci) {
        if (Lane.running()) ci.cancel();
    }
}
