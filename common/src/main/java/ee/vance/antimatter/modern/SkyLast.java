package ee.vance.antimatter.modern;

import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;

import java.util.Set;
import java.util.TreeSet;

/**
 * Without "Improved Fog" the game paints the whole sky first and the land over it: sun, stars, the dark half below the
 * horizon and the disc above it, for every pixel of the window, most of which the land then covers. Here the sky comes
 * after the land and only where nothing stands, the order the game itself uses with Improved Fog. The sky's corners are
 * put to the far end of the depth range, so the graphics card can leave out covered blocks of pixels at once.
 */
public final class SkyLast {
    /** Set in the sky's pipelines: the corners go to the far end. */
    public static final String FAR = "ANTIMATTER_FAR";
    /** 1/4096: the sky's nearest point in the picture is a few blocks away, so it lies where land would be after several thousand blocks. */
    private static final String TRACE = "0.000244140625";
    private static final Set<String> FILES = Set.of("sky", "sky_occluder", "position_color", "position_tex", "position_tex_color", "stars");
    private static final Set<String> READY = new TreeSet<>();
    private static long frames;

    private SkyLast() {
    }

    /** One of the sky's vertex shaders, able to put its corners at the far end; or the same text for any other file. */
    static synchronized String shader(String path, String text) {
        String name = path.substring(path.lastIndexOf('/') + 1, path.length() - 4);
        if (!FILES.contains(name)) return text;
        int end = text.lastIndexOf('}');
        if (Shaders.count(text, "void main() {") != 1 || Shaders.count(text, "gl_Position = ") != 1 || end < 0 || !text.substring(end + 1).isBlank()) {
            READY.remove(name);
            Log.warn("Sky after land: " + name + ".vsh is not the known text, so the sky is drawn first as in the game");
            return text;
        }
        READY.add(name);
        // The shapes of the sky keep a trace of their own depth: the near and the far edge of the view cut them as before (a corner
        // straight above the eye has w = 0 when the player looks level, and nothing may be drawn from it), and it is still behind all land.
        String zero = name.equals("sky_occluder") ? "0.0" : "gl_Position.z * " + TRACE, one = name.equals("sky_occluder") ? "-gl_Position.w" : "(gl_Position.z + gl_Position.w) * " + TRACE + " - gl_Position.w";
        return text.substring(0, end) + "#ifdef " + FAR + "\n#ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE\n    gl_Position.z = " + zero + ";\n#else\n    gl_Position.z = " + one + "; // OpenGL without clip control (macOS): depth goes from -1 to 1\n#endif\n#endif\n" + text.substring(end);
    }

    /** Whether the sky of this frame may wait for the land. */
    public static boolean on() {
        if (!Feature.SKY_LAST.on() || ShaderBridge.packActive() || READY.size() != FILES.size()) return false;
        frames++;
        return true;
    }

    public static String stats() {
        return "Sky after land: " + (Feature.SKY_LAST.on() ? frames + " frames" + (READY.size() == FILES.size() ? "" : ", " + READY.size() + " of " + FILES.size() + " shaders known") : "off");
    }
}
