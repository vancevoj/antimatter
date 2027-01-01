package ee.vance.antimatter.loop;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GlStateManager;

final class WindowState {
    private WindowState() { }

    static boolean allowed(Minecraft mc) { return !mc.entityRenderer.isShaderActive(); }

    /** What Framebuffer.framebufferRender leaves behind; the next frame starts from there. */
    static void restore(int w, int h) {
        GlStateManager.disableDepth();
        GlStateManager.matrixMode(5889);
        GlStateManager.loadIdentity();
        GlStateManager.ortho(0, w, h, 0, 1000, 3000);
        GlStateManager.matrixMode(5888);
        GlStateManager.loadIdentity();
        GlStateManager.translate(0, 0, -2000F);
        GlStateManager.viewport(0, 0, w, h);
        GlStateManager.enableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableAlpha();
        GlStateManager.disableBlend();
        GlStateManager.enableColorMaterial();
        GlStateManager.color(1, 1, 1, 1);
        GlStateManager.bindTexture(0);
        GlStateManager.depthMask(true);
        GlStateManager.colorMask(true, true, true, true);
    }
}
