package ee.vance.antimatter.mixin.animtex;

import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererAnimMixin {
    @Inject(method = "render", at = @At("HEAD"))
    private void antimatter$menuSprites(CallbackInfo ci) {
        AnimTex.menuFrame();
    }
}
