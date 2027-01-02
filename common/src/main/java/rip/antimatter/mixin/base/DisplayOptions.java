package rip.antimatter.mixin.base;

import rip.antimatter.early.GameOptions;
import net.minecraft.client.renderer.RenderGlobal;
import net.minecraft.client.settings.GameSettings;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(RenderGlobal.class)
abstract class DisplayOptions {
    @org.spongepowered.asm.mixin.injection.ModifyArg(method = "loadRenderers", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/block/BlockLeaves;setGraphicsLevel(Z)V"), index = 0)
    private boolean am$leaves(boolean fancy) {
        return fancy || rip.antimatter.core.Feature.LEAF_CULL.on();
    }

    @Redirect(method = "renderClouds", at = @At(value = "FIELD", target = "Lnet/minecraft/client/settings/GameSettings;fancyGraphics:Z"))
    private boolean am$clouds(GameSettings o) { return GameOptions.fancyClouds(o.fancyGraphics); }
}
