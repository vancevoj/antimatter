package ee.vance.antimatter.forge;

import ee.vance.antimatter.gl.GL;
import org.lwjgl.opengl.GL11;

/** Keep Forge's loading text out of the client's state, matrices and batch queue.
 * The splash thread starts after startup begins and joins before it returns. */
public final class FontGL {
    private static Thread client;

    private FontGL() { }

    public static void loading(boolean start) {
        client = start ? Thread.currentThread() : null;
    }

    private static boolean splash() { return client != null && client != Thread.currentThread(); }

    public static void glColor4f(float r, float g, float b, float a) {
        if (splash()) GL11.glColor4f(r, g, b, a); else GL.glColor4f(r, g, b, a);
    }
    public static void glEnable(int cap) {
        if (splash()) GL11.glEnable(cap); else GL.glEnable(cap);
    }
    public static void glDisable(int cap) {
        if (splash()) GL11.glDisable(cap); else GL.glDisable(cap);
    }
    public static void glBegin(int mode) {
        if (splash()) GL11.glBegin(mode); else GL.glBegin(mode);
    }
    public static void glTexCoord2f(float u, float v) {
        if (splash()) GL11.glTexCoord2f(u, v); else GL.glTexCoord2f(u, v);
    }
    public static void glVertex3f(float x, float y, float z) {
        if (splash()) GL11.glVertex3f(x, y, z); else GL.glVertex3f(x, y, z);
    }
    public static void glEnd() {
        if (splash()) GL11.glEnd(); else GL.glEnd();
    }
}
