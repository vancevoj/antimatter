package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;

@Mixin(Minecraft.class)
abstract class WindowClear {
    @Redirect(method="runGameLoop",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/GlStateManager;clear(I)V",ordinal=0))
    private void am$window(int mask) {
        Minecraft mc=(Minecraft)(Object)this;
        if (Feature.WINDOW_CLEAR.on() && !rip.antimatter.frame.WindowReturn.fullFrame()
                && OpenGlHelper.isFramebufferEnabled() && !mc.skipRenderWorld
                && (!Feature.DIRECT.on() && !Feature.PRESENT_DIRECT.on() || mc.theWorld!=null && mc.currentScreen==null)
                && !mc.entityRenderer.isShaderActive() && !rip.antimatter.shading.Shaders.active()
                && mc.getFramebuffer().framebufferWidth==mc.displayWidth && mc.getFramebuffer().framebufferHeight==mc.displayHeight)
            mask &= ~16384;
        GlStateManager.clear(mask);
    }
}
