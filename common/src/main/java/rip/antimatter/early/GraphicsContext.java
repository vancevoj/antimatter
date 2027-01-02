package rip.antimatter.early;

import rip.antimatter.core.Feature;
import org.lwjgl.opengl.ContextAttribs;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.PixelFormat;
import org.lwjgl.LWJGLException;

/** Legacy menus still need the compatibility profile, including matrices and quads. */
public final class GraphicsContext {
    private GraphicsContext() {}
    /** Both the game and Forge go through here. Forge still sets its stencil flag. */
    public static void display(PixelFormat format) throws LWJGLException {
        if (!Instant.reuse()) create(format);
    }
    private static final String OS = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
    private static final boolean APPLE = OS.startsWith("mac") || OS.startsWith("darwin");

    // A Windows window belongs to the thread that drains its messages.
    // Cocoa also needs the thread the launcher selected for the client.
    static boolean keepOwner() {
        return APPLE || OS.startsWith("windows") || Boolean.getBoolean("antimatter.ownerWindow");
    }

    public static void create(PixelFormat format) throws LWJGLException {
        // Apple only offers newer versions as core contexts. These games need compatibility.
        if (!APPLE && Feature.GL_FULL_CONTEXT.on()) {
            for (int v : new int[]{46,45,44,43,42,41,40,33,32}) {
                try {
                    Display.create(format,new ContextAttribs(v/10,v%10).withProfileCompatibility(true));
                    return;
                } catch (LWJGLException | IllegalArgumentException unsupported) {
                    if (Display.isCreated()) return;
                }
            }
        }
        Display.create(format);
    }
}
