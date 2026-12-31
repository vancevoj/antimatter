package ee.vance.antimatter.mixin.fontprep;

import com.mojang.blaze3d.font.GlyphProvider;
import ee.vance.antimatter.boot.FontPrep;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.IntList;
import net.minecraft.client.gui.font.FontOption;
import net.minecraft.client.gui.font.FontSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Set;

@Mixin(FontSet.class)
abstract class FontSetPrepMixin {
    @Shadow @Final private Int2ObjectMap<IntList> glyphsByWidth;

    @Inject(method = "selectProviders", at = @At("HEAD"), cancellable = true)
    private void antimatter$ready(List<GlyphProvider.Conditional> providers, Set<FontOption> options, CallbackInfoReturnable<List<GlyphProvider>> cir) {
        FontPrep.Selected s = FontPrep.take(providers, options);
        if (s == null) return;
        glyphsByWidth.putAll(s.byWidth());
        cir.setReturnValue(s.active());
    }
}
