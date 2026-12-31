package ee.vance.antimatter.mixin.glyphs;

import com.mojang.blaze3d.font.UnbakedGlyph;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.memory.PackedGlyphs;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.client.gui.font.CodepointMap;
import net.minecraft.client.gui.font.providers.UnihexProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.VarHandle;

/** The large font's glyphs are kept packed, see {@link PackedGlyphs}. */
@Mixin(UnihexProvider.class)
public abstract class UnihexProviderMixin {
    @Shadow private CodepointMap<UnihexProvider.Glyph> glyphs;
    @Unique private PackedGlyphs antimatter$packed;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$pack(CallbackInfo ci) {
        PackedGlyphs p = Feature.MEM_GLYPHS.on() ? PackedGlyphs.of(glyphs) : null;
        if (p != null) {
            antimatter$packed = p;
            glyphs = null;
        }
        VarHandle.releaseFence(); // the field is no longer final: made on a loading thread, read by the render thread
    }

    @Inject(method = "getGlyph", at = @At("HEAD"), cancellable = true)
    private void antimatter$glyph(int codepoint, CallbackInfoReturnable<UnbakedGlyph> cir) {
        if (antimatter$packed != null) cir.setReturnValue(antimatter$packed.get(codepoint));
    }

    @Inject(method = "getSupportedGlyphs", at = @At("HEAD"), cancellable = true)
    private void antimatter$all(CallbackInfoReturnable<IntSet> cir) {
        if (antimatter$packed != null) cir.setReturnValue(antimatter$packed.codepoints());
    }
}
