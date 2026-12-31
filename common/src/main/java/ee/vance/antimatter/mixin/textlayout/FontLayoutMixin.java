package ee.vance.antimatter.mixin.textlayout;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.TextLayout;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.font.FontSet;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Strings and sequences drawn from a kept layout (see {@link TextLayout}). */
@Mixin(Font.class)
public abstract class FontLayoutMixin implements TextLayout.Host {
    @Shadow @Final boolean filterFishyGlyphs;

    @Unique
    private final TextLayout.Caches antimatter$layouts = new TextLayout.Caches();

    @Shadow
    abstract FontSet getFontSet(ResourceLocation fontLocation);

    @Override
    public FontSet antimatter$fontSet(ResourceLocation font) {
        return this.getFontSet(font);
    }

    @Override
    public boolean antimatter$fishy() {
        return this.filterFishyGlyphs;
    }

    @Override
    public TextLayout.Caches antimatter$caches() {
        return this.antimatter$layouts;
    }

    @Inject(method = "renderText(Ljava/lang/String;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)F",
            at = @At("HEAD"), cancellable = true)
    private void antimatter$layoutString(String text, float x, float y, int color, boolean dropShadow, Matrix4f matrix, MultiBufferSource buffer,
                                         Font.DisplayMode mode, int bg, int light, CallbackInfoReturnable<Float> cir) {
        if (TextLayout.vanilla((Font) (Object) this)) {
            return;
        }
        try {
            cir.setReturnValue(TextLayout.render((Font) (Object) this, text, x, y, color, dropShadow, matrix, buffer, mode, bg, light));
        } catch (Throwable t) {
            Guard.fail(Feature.TEXT_LAYOUT, t);
        }
    }

    @Inject(method = "renderText(Lnet/minecraft/util/FormattedCharSequence;FFIZLorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource;Lnet/minecraft/client/gui/Font$DisplayMode;II)F",
            at = @At("HEAD"), cancellable = true)
    private void antimatter$layoutSequence(FormattedCharSequence text, float x, float y, int color, boolean dropShadow, Matrix4f matrix, MultiBufferSource buffer,
                                           Font.DisplayMode mode, int bg, int light, CallbackInfoReturnable<Float> cir) {
        if (TextLayout.vanilla((Font) (Object) this)) {
            return;
        }
        try {
            cir.setReturnValue(TextLayout.render((Font) (Object) this, text, x, y, color, dropShadow, matrix, buffer, mode, bg, light));
        } catch (Throwable t) {
            Guard.fail(Feature.TEXT_LAYOUT, t);
        }
    }
}
