package ee.vance.antimatter.mixin.rendercore;

import ee.vance.antimatter.rendercore.FastShader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Frame start, after the frame's queued tasks ran (where mods upload or relink shaders): the core forgets what it sent
 * to every program, so a program relinked behind vanilla's back gets its sampler units and uniforms again.
 */
@Mixin(GameRenderer.class)
public abstract class FrameStartCoreMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$frameStart(DeltaTracker deltaTracker, boolean renderLevel, CallbackInfo ci) {
        FastShader.forgetPrograms();
    }
}
