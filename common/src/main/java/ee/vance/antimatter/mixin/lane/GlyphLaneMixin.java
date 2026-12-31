package ee.vance.antimatter.mixin.lane;

import ee.vance.antimatter.lane.Lane;
import net.minecraft.client.gui.font.glyphs.BakedGlyph;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A character is put into its texture by one half at a time. */
@Mixin(targets = "net.minecraft.client.gui.font.FontSet$DelayedBake")
public abstract class GlyphLaneMixin {
    @Shadow private BakedGlyph baked;

    @Inject(method = "get()Lnet/minecraft/client/gui/font/glyphs/BakedGlyph;", at = @At("HEAD"))
    private void antimatter$join(CallbackInfoReturnable<BakedGlyph> ci) {
        if (baked == null) Lane.join();
    }
}
