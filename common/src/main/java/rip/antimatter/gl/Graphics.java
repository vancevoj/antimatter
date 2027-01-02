package rip.antimatter.gl;

import rip.antimatter.core.Feature;
import org.lwjgl.opengl.GL11;

/** Match the matrices used by the text and model batches, including with the state cache disabled. */
public final class Graphics {
    private Graphics() {}

    public static void pushMatrix() {
        if (Feature.GL.on()) GL.glPushMatrix();
        else GL11.glPushMatrix();
    }

    public static void popMatrix() {
        if (Feature.GL.on()) GL.glPopMatrix();
        else GL11.glPopMatrix();
    }

    public static void translate(float x, float y, float z) {
        if (Feature.GL.on()) GL.glTranslatef(x, y, z);
        else GL11.glTranslatef(x, y, z);
    }

    public static void scale(float x, float y, float z) {
        if (Feature.GL.on()) GL.glScalef(x, y, z);
        else GL11.glScalef(x, y, z);
    }

    public static void rotate(float angle, float x, float y, float z) {
        if (Feature.GL.on()) GL.glRotatef(angle, x, y, z);
        else GL11.glRotatef(angle, x, y, z);
    }

    public static void color(float r, float g, float b, float a) {
        if (Feature.GL.on()) GL.glColor4f(r, g, b, a);
        else GL11.glColor4f(r, g, b, a);
    }

    public static void bindTexture(int id) {
        if (Feature.GL.on()) GL.glBindTexture(3553, id);
        else GL11.glBindTexture(3553, id);
    }

    public static void depthMask(boolean write) {
        if (Feature.GL.on()) GL.glDepthMask(write);
        else GL11.glDepthMask(write);
    }

    public static void alphaFunc(int func, float ref) {
        if (Feature.GL.on()) GL.glAlphaFunc(func, ref);
        else GL11.glAlphaFunc(func, ref);
    }

    public static void blendFunc(int src, int dst) {
        if (Feature.GL.on()) GL.glBlendFunc(src, dst);
        else GL11.glBlendFunc(src, dst);
    }

    public static void tryBlendFuncSeparate(int s, int d, int a, int b) {
        if (Feature.GL.on()) GL.glBlendFuncSeparate(s, d, a, b);
        else net.minecraft.client.renderer.OpenGlHelper.glBlendFunc(s, d, a, b);
    }

    public static void enableAlpha() {
        if (Feature.GL.on()) GL.glEnable(3008);
        else GL11.glEnable(3008);
    }

    public static void disableAlpha() {
        if (Feature.GL.on()) GL.glDisable(3008);
        else GL11.glDisable(3008);
    }

    public static void enableBlend() {
        if (Feature.GL.on()) GL.glEnable(3042);
        else GL11.glEnable(3042);
    }

    public static void disableBlend() {
        if (Feature.GL.on()) GL.glDisable(3042);
        else GL11.glDisable(3042);
    }

    public static void disableLighting() {
        if (Feature.GL.on()) GL.glDisable(2896);
        else GL11.glDisable(2896);
    }

    public static void disableRescaleNormal() {
        if (Feature.GL.on()) GL.glDisable(32826);
        else GL11.glDisable(32826);
    }

    public static void enableTexture2D() {
        if (Feature.GL.on()) GL.glEnable(3553);
        else GL11.glEnable(3553);
    }

    public static void enableDepth() {
        if (Feature.GL.on()) GL.glEnable(2929);
        else GL11.glEnable(2929);
    }

    public static void disableDepth() {
        if (Feature.GL.on()) GL.glDisable(2929);
        else GL11.glDisable(2929);
    }

    public static void clear(int mask) {
        if (Feature.GL.on()) GL.glClear(mask);
        else GL11.glClear(mask);
    }

    public static void setFogStart(float edge) {
        if (Feature.GL.on()) GL.glFogf(2915, edge);
        else GL11.glFogf(2915, edge);
    }

    public static void setFogEnd(float edge) {
        if (Feature.GL.on()) GL.glFogf(2916, edge);
        else GL11.glFogf(2916, edge);
    }
}
