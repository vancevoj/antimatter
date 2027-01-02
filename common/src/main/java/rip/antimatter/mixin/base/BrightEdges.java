package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.Minecraft;
import net.minecraft.world.border.WorldBorder;
import net.minecraft.client.renderer.GlStateManager;

@Mixin(GuiIngame.class)
abstract class BrightEdges {
    @Inject(method="renderVignette",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/GlStateManager;disableDepth()V"),cancellable=true,require=0)
    private void am$unshaded(CallbackInfo ci) {
        if (!Feature.GUI_VIGNETTE.on() || ((GuiIngame)(Object)this).prevVignetteBrightness!=0.0F
                || rip.antimatter.shading.Shaders.active()) return;
        Minecraft game=Minecraft.getMinecraft();
        WorldBorder border=game.theWorld.getWorldBorder();
        double area=Math.min(border.getResizeSpeed()*border.getWarningTime()*1000.0,
                Math.abs(border.getTargetSize()-border.getDiameter()));
        if (border.getClosestDistance(game.thePlayer)<Math.max(border.getWarningDistance(),area)) return;
        GlStateManager.depthMask(true);
        GlStateManager.enableDepth();
        GlStateManager.color(1,1,1,1);
        GlStateManager.tryBlendFuncSeparate(770,771,1,0);
        ci.cancel();
    }
}
