package ee.vance.antimatter.mixin.text;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.entity.Signs;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.tileentity.TileEntitySignRenderer;
import net.minecraft.tileentity.TileEntitySign;
import net.minecraft.util.IChatComponent;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

import java.util.List;

@Mixin(TileEntitySignRenderer.class)
abstract class SignRendererMixin {
    @Unique private static final String am$textIn = "renderTileEntityAt(Lnet/minecraft/tileentity/TileEntitySign;DDDFI)V";

    @Redirect(method = am$textIn, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/GuiUtilRenderComponents;splitText(Lnet/minecraft/util/IChatComponent;ILnet/minecraft/client/gui/FontRenderer;ZZ)Ljava/util/List;"))
    private List<IChatComponent> am$split(IChatComponent c, int width, FontRenderer f, boolean a, boolean b, TileEntitySign t, double x, double y, double z, float partial, int stage) {
        return Feature.TEXT.on() ? Signs.split(t, c, width, f, a, b) : GuiUtilRenderComponents.splitText(c, width, f, a, b);
    }

    @Redirect(method = am$textIn, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/IChatComponent;getFormattedText()Ljava/lang/String;"))
    private String am$text(IChatComponent c, TileEntitySign t, double x, double y, double z, float partial, int stage) { return Feature.TEXT.on() ? Signs.text(t, c) : c.getFormattedText(); }
}
