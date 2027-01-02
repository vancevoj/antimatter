package rip.antimatter.early;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.GlStateManager;

/** Draw with the user's font and with the same transform stack the text batch uses. */
final class GameFont {
    private static FontRenderer font() { return Minecraft.getMinecraft().fontRendererObj; }
    static int width(String text) { return font().getStringWidth(text); }
    static boolean inWorld() { return Minecraft.getMinecraft().theWorld != null; }
    static boolean paused() { return Minecraft.getMinecraft().isGamePaused(); }
    static void sync() {
        if (Feature.GL.on()) GL.sync();
    }

    static void draw(String s, float x, float y, float k, int color) {
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate(x, y, 0f);
            GlStateManager.scale(k, k, 1f);
            GlStateManager.enableTexture2D();
            GlStateManager.disableLighting();
            GlStateManager.disableDepth();
            GlStateManager.enableBlend();
            GlStateManager.blendFunc(770, 771);
            GlStateManager.enableAlpha();
            GlStateManager.alphaFunc(516, 0.01f);
            // The launcher and Forge can hand over a context different from the cached state.
            sync();
            org.lwjgl.opengl.GL11.glEnable(3553);
            org.lwjgl.opengl.GL11.glEnable(3042);
            org.lwjgl.opengl.GL11.glBlendFunc(770, 771);
            font().drawString(s, 0, 0, color);
        } finally {
            GlStateManager.color(1, 1, 1, 1);
            GlStateManager.popMatrix();
            sync();
        }
    }

    static void finish() {
        GlStateManager.enableAlpha();
        GlStateManager.alphaFunc(516, .1f);
        GlStateManager.enableDepth();
        GlStateManager.disableBlend();
        GlStateManager.color(1, 1, 1, 1);
        sync();
    }
}
