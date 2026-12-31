package ee.vance.antimatter.mixin.fontprep;

import com.mojang.blaze3d.font.GlyphProvider;
import ee.vance.antimatter.boot.FontPrep;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.font.FontManager;
import net.minecraft.client.gui.font.FontOption;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

/** The list of characters of a font is made by the thread that loaded it, not by the game thread when the font is put in (see {@link FontPrep}). */
@Mixin(FontManager.class)
abstract class FontManagerPrepMixin {
    @Shadow
    private static Set<FontOption> getFontOptions(net.minecraft.client.Options options) {
        throw new AssertionError();
    }

    @Inject(method = "prepare", at = @At("HEAD"))
    private void antimatter$begin(CallbackInfoReturnable<?> cir) {
        if (Feature.BOOT_FONT.on()) FontPrep.begin(getFontOptions(Minecraft.getInstance().options));
    }

    @Inject(method = "finalizeProviderLoading", at = @At("HEAD"), cancellable = true)
    private void antimatter$cold(List<GlyphProvider.Conditional> list, GlyphProvider.Conditional fallback, CallbackInfo ci) {
        if (!Feature.BOOT_FONT.on() || !FontPrep.nothingToWarm(list)) return;
        list.add(0, fallback);
        FontPrep.prepare(list);
        ci.cancel();
    }

    @Inject(method = "finalizeProviderLoading", at = @At("RETURN"))
    private void antimatter$select(List<GlyphProvider.Conditional> list, GlyphProvider.Conditional fallback, CallbackInfo ci) {
        if (Feature.BOOT_FONT.on()) FontPrep.prepare(list);
    }

    @Inject(method = "apply", at = @At("RETURN"))
    private void antimatter$done(CallbackInfo ci) {
        FontPrep.done();
    }
}
