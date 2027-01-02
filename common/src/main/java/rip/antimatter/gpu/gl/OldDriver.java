package rip.antimatter.gpu.gl;

import org.lwjgl.opengl.GLCapabilities;
import rip.antimatter.core.Config;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Guard;
import rip.antimatter.core.Log;

import java.util.Set;

/**
 * Minecraft asks for OpenGL 3.2, but a translator such as GL4ES on Android answers with less and lets the game run on what it has. Java ends the
 * whole game when a function is called that the driver does not have, so everything of Antimatter that talks to the driver itself stays out
 * there. What works on the processor goes on.
 */
final class OldDriver {
    /** The features that speak to the driver, by the first word of their name. */
    private static final Set<String> DRAWS = Set.of("animTex", "drc", "frame", "gl", "gui", "oled", "present", "render", "replay", "shaders", "syncTrim", "terrain");
    private static final Set<String> MORE = Set.of("chunks.uploadBudget", "pacing.antiLag", "pacing.fence", "pacing.presentLock", "probe", "probe.forensics", "ui.shotWork", "text.tagBatch", "join.sectionBuffers");

    private OldDriver() {
    }

    static boolean draws(Feature f) {
        int dot = f.id.indexOf('.');
        return DRAWS.contains(dot < 0 ? f.id : f.id.substring(0, dot)) || MORE.contains(f.id);
    }

    /** Whether the driver has what Antimatter's own drawing is made of. */
    static boolean enough(GLCapabilities c) {
        return c.OpenGL32 && c.glFenceSync != 0;
    }

    static void stepAside(String version) {
        int n = 0;
        for (Feature f : Feature.values()) {
            if (!draws(f)) continue;
            if (f.on()) n++;
            Guard.disable(f, "needs OpenGL 3.2");
        }
        Config.loadingScreen = false;
        Log.warn("This graphics driver has less than OpenGL 3.2 (" + version + "), which Minecraft itself asks for. The game draws everything itself: " + n + " of Antimatter's features are off, those that work on the processor go on.");
    }
}
