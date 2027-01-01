package ee.vance.antimatter.loop;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.gl.GL;
import net.minecraft.client.Minecraft;

final class WindowState {
    private WindowState() { }

    static boolean allowed(Minecraft mc) {
        return Feature.GL.on() && mc.entityRenderer.theShaderGroup == null;
    }

    /** Reestablish the state expected after a full-screen copy on this fixed-function client. */
    static void restore(int w, int h) {
        GL.glDisable(2929);
        GL.glMatrixMode(5889);
        GL.glLoadIdentity();
        GL.glOrtho(0, w, h, 0, 1000, 3000);
        GL.glMatrixMode(5888);
        GL.glLoadIdentity();
        GL.glTranslatef(0, 0, -2000);
        GL.glViewport(0, 0, w, h);
        GL.glEnable(3553);
        GL.glDisable(2896);
        GL.glDisable(3008);
        GL.glDisable(3042);
        GL.glColor4f(1, 1, 1, 1);
        GL.glEnable(2903);
        GL.glBindTexture(3553, 0);
        GL.glDepthMask(true);
        GL.glColorMask(true, true, true, true);
    }
}
