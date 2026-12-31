package ee.vance.antimatter.mixin.fontprep;

import com.mojang.blaze3d.font.GlyphProvider;
import ee.vance.antimatter.boot.stage.FontPreparation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.gui.font.FontManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(FontManager.class)
public abstract class FontManagerMixin {
    // Keep vanilla's fallback insertion. What follows just walks the union of supported
    // characters to prime lazy providers. FontSet still does its own ordered selection.
    @Inject(method = "finalizeProviderLoading", at = @At(value = "INVOKE",
            target = "Ljava/util/List;add(ILjava/lang/Object;)V", shift = At.Shift.AFTER), cancellable = true)
    private void antimatter$skipWarmup(List<GlyphProvider.Conditional> providers, GlyphProvider.Conditional fallback, CallbackInfo ci) {
        if (!Feature.BOOT_FONT.on()) return;
        try {
            if (FontPreparation.alreadyLoaded(providers)) ci.cancel();
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_FONT, t);
        }
    }
}
