package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.gui.GuiIngame;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.Minecraft;
import rip.antimatter.gl.Graphics;

@Mixin(GuiIngame.class)
abstract class BrightEdges {
    @Inject(method="renderVignette",at=@At(value="INVOKE",target="Lorg/lwjgl/opengl/GL11;glDisable(I)V",ordinal=0,remap=false),cancellable=true,require=0)
    private void am$unshaded(CallbackInfo ci) {
        if (!Feature.GUI_VIGNETTE.on() || ((GuiIngame)(Object)this).prevVignetteBrightness!=0.0F
                || rip.antimatter.shading.Shaders.active()) return;
        Graphics.depthMask(true);
        Graphics.enableDepth();
        Graphics.color(1,1,1,1);
        Graphics.tryBlendFuncSeparate(770,771,1,0);
        ci.cancel();
    }
}
