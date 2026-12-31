package ee.vance.antimatter.rendercore;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.ShaderInstance;

import java.lang.reflect.Method;

/**
 * Render core: vanilla's shader protocol at the cost of what changed. Same GL state at every draw.
 *
 * <ul>
 *   <li>{@code setDefaultUniforms}: the 12 sampler names are constants instead of 12 new strings per draw (the sampler
 *       map gets equal keys and the same values).</li>
 *   <li>{@code apply}: a sampler's location is the one {@code updateLocations} looked up at load (vanilla asks GL again
 *       by name on every apply), and its texture unit, a constant per program, is set once (vanilla sets it again on
 *       every apply). Texture binds and the program go through vanilla's cached setters as before.</li>
 *   <li>{@code Uniform.upload}: vanilla 1.21.1 uploads every uniform of the shader on every apply (its dirty check is
 *       empty). A program keeps its uniform values, so a value equal to the one this uniform last uploaded is not sent
 *       again.</li>
 * </ul>
 * Each piece steps aside when another mod's mixin touches the same method (it may rely on the vanilla body), and all of
 * them while an Iris shader pack is in use (its programs own their uniforms). Render thread only.
 */
public final class FastShader {
    public static final String[] SAMPLER_NAMES = new String[12];

    static {
        for (int i = 0; i < 12; i++) {
            SAMPLER_NAMES[i] = ("Sampler" + i).intern();
        }
    }

    private static boolean checked;
    private static boolean defaultsOk;
    private static boolean applyOk;
    private static boolean uploadOk;
    private static boolean clearOk;
    private static long irisFrame = -1;
    private static boolean irisPack;

    /**
     * What the core remembers about a program (sampler units set, uniform values sent) is valid for one epoch only. A
     * program's uniforms are reset whenever it is linked again, and other mods do that behind vanilla's back (Veil
     * relinks vanilla's programs with its own compiled shaders after the title screen is up). Vanilla sets every
     * sampler unit and uploads every uniform on every apply, so it never notices; the core forgets at every frame start
     * (after the frame's queued tasks), at the swap, and at every program link or delete through vanilla's
     * wrappers. The first apply of a program in an epoch sends everything, as vanilla does.
     */
    public static int programEpoch;
    static long epochs;
    /** Inside vanilla's VertexBuffer draw (its apply is not foreign). */
    public static boolean inVboDraw;

    public static void forgetPrograms() {
        programEpoch++;
        epochs++;
        // texture filters remembered by setFilter last one epoch too (a raw parameter change is corrected next frame)
        textureParamGen++;
    }

    private static Object[] texStates;
    private static boolean texTried;

    /**
     * GlStateManager's texture cache stops claiming a binding on {@code unit} (-1, vanilla's own "unknown" after a
     * texture delete), so the next bind there reaches GL. No GL call. False when the cache cannot be reached (the caller
     * then unbinds as vanilla does).
     */
    public static boolean forgetUnit(int unit) {
        Object[] states = texStates;
        if (states == null) {
            if (texTried) {
                return false;
            }
            texTried = true;
            try {
                java.lang.reflect.Field f = com.mojang.blaze3d.platform.GlStateManager.class.getDeclaredField("TEXTURES");
                f.setAccessible(true);
                states = (Object[]) f.get(null);
                if (states.length == 0 || !(states[0] instanceof ee.vance.antimatter.mixin.rendercore.TextureStateCoreAccessor)) {
                    throw new IllegalStateException("unexpected texture cache " + states.getClass());
                }
                texStates = states;
            } catch (Throwable t) {
                Log.info("Render core: GlStateManager's texture cache not reachable (" + t + "); sampler units are unbound after each draw as vanilla does");
                return false;
            }
        }
        if (unit >= states.length) {
            return false;
        }
        ((ee.vance.antimatter.mixin.rendercore.TextureStateCoreAccessor) states[unit]).antimatter$setBinding(-1);
        return true;
    }

    /** Bumped by every texture parameter, image or delete call outside AbstractTexture.setFilter. */
    public static long textureParamGen;
    public static boolean inSetFilter;
    private static boolean filterOk;
    static long filterSkips;
    static long uploadsSkipped;
    static long uploadsSent;
    static long samplerLookupsSaved;

    private FastShader() {
    }

    private static void check() {
        if (checked) {
            return;
        }
        checked = true;
        // Every mixin registered on the class counts (Mixin's applied list can be empty in a pack: a cancelled body
        // here would skip another mod's injection, Sable's and Veil's terrain uniforms in the large test modpack).
        String a = foreign("net/minecraft/client/renderer/ShaderInstance", "setDefaultUniforms");
        String b = foreign("net/minecraft/client/renderer/ShaderInstance", "apply");
        String c = foreign("com/mojang/blaze3d/shaders/Uniform", "upload");
        String d = foreign("net/minecraft/client/renderer/ShaderInstance", "clear");
        String e = foreign("net/minecraft/client/renderer/texture/AbstractTexture", "setFilter");
        filterOk = e == null;
        clearOk = d == null;
        defaultsOk = a == null;
        applyOk = b == null;
        uploadOk = c == null;
        if (a != null || b != null || c != null || d != null || e != null) {
            Log.info("Render core: vanilla's shader protocol kept where other mods patch it: "
                    + (a != null ? "setDefaultUniforms (" + a + ") " : "") + (b != null ? "apply (" + b + ") " : "")
                    + (c != null ? "Uniform.upload (" + c + ") " : "") + (d != null ? "clear (" + d + ") " : "")
                    + (e != null ? "AbstractTexture.setFilter (" + e + ")" : ""));
        }
    }

    /** The first other mod's mixin that touches the method (injector target, merge or overwrite), or null. */
    static String foreign(String internalName, String method) {
        return ee.vance.antimatter.fx.Foreign.touching(internalName, java.util.Set.of(method));
    }

    private static boolean live() {
        return Feature.RENDER_CORE.on() && !irisPackInUse();
    }

    public static boolean defaults() {
        check();
        return defaultsOk && live();
    }

    public static boolean apply() {
        check();
        return applyOk && live();
    }

    public static boolean clear() {
        check();
        return clearOk && live();
    }

    /** AbstractTexture.setFilter may skip parameters it already set. */
    public static boolean textures() {
        check();
        return filterOk && live();
    }

    public static void countFilterSkip() {
        filterSkips++;
    }

    public static boolean upload() {
        check();
        return uploadOk && live();
    }

    /** Draws through the arena: vanilla's own shader class, and no Iris shader pack. */
    static boolean eligible(ShaderInstance shader) {
        return Feature.RENDER_CORE.on() && !irisPackInUse();
    }

    private static Object irisApi;
    private static Method irisInUse;
    private static boolean irisTried;

    /** Iris with a shader pack on (asked once per frame; reflection, no compile dependency). */
    static boolean irisPackInUse() {
        long frame = Frames.frame();
        if (frame == irisFrame) {
            return irisPack;
        }
        irisFrame = frame;
        if (!irisTried) {
            irisTried = true;
            try {
                Class<?> c = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
                irisApi = c.getMethod("getInstance").invoke(null);
                irisInUse = c.getMethod("isShaderPackInUse");
            } catch (Throwable t) {
                irisApi = null;
            }
        }
        if (irisApi == null) {
            return irisPack = false;
        }
        try {
            return irisPack = (Boolean) irisInUse.invoke(irisApi);
        } catch (Throwable t) {
            return irisPack = true;
        }
    }

    public static void countUpload(boolean sent) {
        if (sent) {
            uploadsSent++;
        } else {
            uploadsSkipped++;
        }
    }

    public static void countSamplerLookup() {
        samplerLookupsSaved++;
    }

    public static String stats() {
        long all = uploadsSent + uploadsSkipped;
        return String.format(java.util.Locale.ROOT,
                "Render core shader protocol: %d of %d uniform uploads skipped (%.0f%%, value unchanged), %d sampler name lookups saved, %d texture filter resets skipped, %d program epochs%s",
                uploadsSkipped, all, all == 0 ? 0.0 : 100.0 * uploadsSkipped / all, samplerLookupsSaved, filterSkips, epochs,
                checked && !(defaultsOk && applyOk && uploadOk && clearOk) ? "; partly vanilla (another mod patches it)" : "");
    }
}
