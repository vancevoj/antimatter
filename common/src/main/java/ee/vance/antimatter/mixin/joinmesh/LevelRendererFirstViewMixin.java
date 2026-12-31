package ee.vance.antimatter.mixin.joinmesh;

import ee.vance.antimatter.join.JoinFirstView;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** First view: the player's section meshed on the spot while "Loading terrain" waits for it. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererFirstViewMixin {
    @Inject(method = "compileSections", at = @At("HEAD"))
    private void antimatter$playerSection(Camera camera, CallbackInfo ci) {
        JoinFirstView.compileNow((LevelRenderer) (Object) this);
    }
}
