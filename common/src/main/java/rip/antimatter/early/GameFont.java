package rip.antimatter.early;

import rip.antimatter.core.Feature;
import rip.antimatter.gl.GL;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import rip.antimatter.gl.Graphics;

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
        Graphics.pushMatrix();
        try {
            Graphics.translate(x, y, 0f);
            Graphics.scale(k, k, 1f);
            Graphics.enableTexture2D();
            Graphics.disableLighting();
            Graphics.disableDepth();
            Graphics.enableBlend();
            Graphics.blendFunc(770, 771);
            Graphics.enableAlpha();
            Graphics.alphaFunc(516, 0.01f);
            // The launcher and Forge can hand over a context different from the cached state.
            sync();
            org.lwjgl.opengl.GL11.glEnable(3553);
            org.lwjgl.opengl.GL11.glEnable(3042);
            org.lwjgl.opengl.GL11.glBlendFunc(770, 771);
            font().drawString(s, 0, 0, color);
        } finally {
            Graphics.color(1, 1, 1, 1);
            Graphics.popMatrix();
            sync();
        }
    }

    static void finish() {
        Graphics.enableAlpha();
        Graphics.alphaFunc(516, .1f);
        Graphics.enableDepth();
        Graphics.disableBlend();
        Graphics.color(1, 1, 1, 1);
        sync();
    }
}
