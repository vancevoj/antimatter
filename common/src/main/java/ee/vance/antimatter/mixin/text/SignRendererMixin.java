package ee.vance.antimatter.mixin.text;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.entity.Signs;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.text.ITextComponent;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

import java.util.List;

@Mixin(TileEntitySignRenderer.class)
abstract class SignRendererMixin {
    @Unique private static final String am$textIn = "render(Lnet/minecraft/tileentity/TileEntitySign;DDDFIF)V";

    @Redirect(method = am$textIn, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiUtilRenderComponents;splitText(Lnet/minecraft/util/text/ITextComponent;ILnet/minecraft/client/gui/FontRenderer;ZZ)Ljava/util/List;"))
    private List<ITextComponent> am$split(ITextComponent c, int width, FontRenderer f, boolean a, boolean b, TileEntitySign t, double x, double y, double z, float partial, int stage, float alpha) {
        return Feature.TEXT.on() ? Signs.split(t, c, width, f, a, b) : GuiUtilRenderComponents.splitText(c, width, f, a, b);
    }

    @Redirect(method = am$textIn, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/text/ITextComponent;getFormattedText()Ljava/lang/String;"))
    private String am$text(ITextComponent c, TileEntitySign t, double x, double y, double z, float partial, int stage, float alpha) { return Feature.TEXT.on() ? Signs.text(t, c) : c.getFormattedText(); }
}
