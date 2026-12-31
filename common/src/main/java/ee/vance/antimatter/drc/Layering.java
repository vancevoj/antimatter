package ee.vance.antimatter.drc;

import com.mojang.blaze3d.systems.RenderSystem;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL30C;

/**
 * Splits a frame into a world layer and a screen-fixed layer (hand, screen effects, HUD) without changing a single
 * visible pixel.
 *
 * <p>Vanilla draws the hand and HUD straight over the world. Every vanilla HUD blend is linear in what is below:
 * {@code out = F(src) + dst * G(src)}. Over a whole frame that makes the final pixel {@code V = O + W * T}, with W the
 * world and T the world's transmittance (how much of the world still shows through). The colour channels are left
 * exactly as vanilla draws them; only the main target's alpha channel, which nothing shows, is redirected to carry T:
 * it starts at 1 at the split, and each draw's alpha factors become (ZERO, G) where G is the draw's destination factor.
 * An opaque draw (blending off) runs as blend (ONE, ZERO) for colour, identical by construction, with alpha (ZERO,
 * ZERO). Later, a turned world W' composites as {@code V + (W' - W) * T}. With no turn the frame goes to the window
 * through vanilla's own blit, untouched.
 *
 * <p>Draws that cannot be layered are found at draw time, never from a mod list: destination factors that differ per
 * colour channel, source factors that read the destination, a non-additive equation, partial colour masks, colour
 * clears. Two vanilla draws get exact special handling: the vignette (per-channel multiply, rebuilt in the composite
 * from its texture and colour) and the crosshair (inverts what is below; its few pixels are kept screen-fixed).
 * Overriding happens only while the main target is the bound draw target, so offscreen work (icon atlases, minimaps)
 * keeps its own alpha. Render thread only.
 */
public final class Layering {
    public static final int SPECIAL_NONE = 0;
    public static final int SPECIAL_VIGNETTE = 1;
    public static final int SPECIAL_CROSSHAIR = 2;

    /** Between the split and the frame's blit. */
    public static boolean active;
    /** The override is applied to GL right now. */
    public static boolean live;
    public static int special;

    private static int mainFbo;
    private static int drawFbo;

    // What the game asked for (vanilla GL semantics), tracked while active.
    private static boolean sBlend;
    private static int sSrcRgb;
    private static int sDstRgb;
    private static int sSrcA;
    private static int sDstA;
    private static int sEq = GL14C.GL_FUNC_ADD;
    private static boolean sR = true;
    private static boolean sG = true;
    private static boolean sB = true;
    private static boolean sA = true;

    // Last values written to GL by the override (skip redundant calls).
    private static int aSrcRgb = -1;
    private static int aDstRgb = -1;
    private static int aSrcA = -1;
    private static int aDstA = -1;
    private static int aEq = -1;
    private static int aMask = -1;
    private static boolean enableKnown;

    // Result for this frame.
    public static boolean layerable;
    public static String why = "";
    public static boolean vignette;
    public static final float[] VIGNETTE_COLOR = new float[3];
    public static int vignetteTexture;

    private Layering() {
    }

    /** At the split, with the main target holding the finished world. Reads the real GL blend state once. */
    public static void begin(int mainFramebuffer) {
        mainFbo = mainFramebuffer;
        drawFbo = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        sBlend = GL11C.glIsEnabled(GL11C.GL_BLEND);
        sSrcRgb = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_RGB);
        sDstRgb = GL11C.glGetInteger(GL14C.GL_BLEND_DST_RGB);
        sSrcA = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_ALPHA);
        sDstA = GL11C.glGetInteger(GL14C.GL_BLEND_DST_ALPHA);
        sEq = GL11C.glGetInteger(org.lwjgl.opengl.GL20C.GL_BLEND_EQUATION_RGB);
        int[] m = new int[4];
        GL11C.glGetIntegerv(GL11C.GL_COLOR_WRITEMASK, m);
        sR = m[0] != 0;
        sG = m[1] != 0;
        sB = m[2] != 0;
        sA = m[3] != 0;
        layerable = true;
        why = "";
        vignette = false;
        special = SPECIAL_NONE;
        aSrcRgb = aDstRgb = aSrcA = aDstA = aEq = aMask = -1;
        enableKnown = false;
        active = true;
        apply();
    }

    /** Before the frame's blit: GL gets exactly the state the game asked for. */
    public static void end() {
        if (!active) {
            return;
        }
        active = false;
        special = SPECIAL_NONE;
        apply();
    }

    /** A Guard failure or abort: stop overriding, restore what the game asked for. */
    public static void abort(String reason) {
        if (active) {
            notLayerable(reason);
            end();
        }
    }

    // ------------------------------------------------------------------ hooks (GlStateManager tails)

    // Vanilla's own GL call ran just before each of these hooks, so the matching part of what GL holds is unknown:
    // forget it, then apply again.

    public static void onEnableBlend(boolean on) {
        sBlend = on;
        enableKnown = false;
        apply();
    }

    public static void onBlendFunc(int src, int dst) {
        // glBlendFunc sets the alpha factors too.
        sSrcRgb = src;
        sDstRgb = dst;
        sSrcA = src;
        sDstA = dst;
        aSrcRgb = aDstRgb = aSrcA = aDstA = -1;
        apply();
    }

    public static void onBlendFuncSeparate(int srcRgb, int dstRgb, int srcA, int dstA) {
        sSrcRgb = srcRgb;
        sDstRgb = dstRgb;
        sSrcA = srcA;
        sDstA = dstA;
        aSrcRgb = aDstRgb = aSrcA = aDstA = -1;
        apply();
    }

    public static void onBlendEquation(int mode) {
        sEq = mode;
        aEq = -1;
        apply();
    }

    public static void onColorMask(boolean r, boolean g, boolean b, boolean a) {
        sR = r;
        sG = g;
        sB = b;
        sA = a;
        aMask = -1;
        apply();
    }

    public static void onBind(int target, int fb) {
        if (target == GL30C.GL_FRAMEBUFFER || target == GL30C.GL_DRAW_FRAMEBUFFER) {
            drawFbo = fb;
            apply();
        }
    }

    public static void setSpecial(int s) {
        special = s;
        if (active) {
            apply();
        }
    }

    /** A draw is about to run while the overlay phase is active. */
    public static void beforeDraw() {
        boolean want = drawFbo == mainFbo && !offscreen();
        if (want != live) {
            apply();
        }
        if (live) {
            onDraw();
        }
    }

    private static void onDraw() {
        if (!layerable) {
            return;
        }
        if (special == SPECIAL_VIGNETTE && sBlend && sSrcRgb == GL11C.GL_ZERO && sDstRgb == GL11C.GL_ONE_MINUS_SRC_COLOR
                && sEq == GL14C.GL_FUNC_ADD) {
            float[] c = RenderSystem.getShaderColor();
            VIGNETTE_COLOR[0] = c[0];
            VIGNETTE_COLOR[1] = c[1];
            VIGNETTE_COLOR[2] = c[2];
            vignetteTexture = RenderSystem.getShaderTexture(0);
            vignette = true;
            return;
        }
        if (special == SPECIAL_CROSSHAIR) {
            return; // its pixels are made screen-fixed (alpha factors ZERO, ZERO)
        }
        String bad = check(sBlend, sSrcRgb, sDstRgb, sEq, sR, sG, sB);
        if (bad != null) {
            notLayerable(bad);
        }
        if (sBlend && (readsDstAlpha(sSrcRgb) || readsDstAlpha(sDstRgb))) {
            notLayerable("a draw blends with destination alpha");
        }
    }

    /** glClear on the main target while live. */
    public static void onClear(int mask) {
        if ((mask & GL11C.GL_COLOR_BUFFER_BIT) != 0) {
            notLayerable("a colour clear over the frame");
        }
    }

    private static void notLayerable(String reason) {
        if (layerable) {
            layerable = false;
            why = reason;
        }
    }

    // ------------------------------------------------------------------ mapping

    /** Null when a draw with this state layers exactly, else the reason. Pure, unit tested. */
    public static String check(boolean blend, int src, int dst, int eq, boolean r, boolean g, boolean b) {
        if (!(r == g && g == b)) {
            return "a partial colour mask";
        }
        if (!blend) {
            return null;
        }
        if (eq != GL14C.GL_FUNC_ADD) {
            return "blend equation 0x" + Integer.toHexString(eq);
        }
        if (readsDst(src)) {
            return "source factor 0x" + Integer.toHexString(src) + " reads the destination";
        }
        if (transmittanceFactor(dst) < 0) {
            return "destination factor 0x" + Integer.toHexString(dst) + " differs per channel";
        }
        return null;
    }

    /** The alpha-channel factor that carries the world's transmittance through a draw with this colour dst factor. */
    public static int transmittanceFactor(int dst) {
        return switch (dst) {
            case GL11C.GL_ZERO, GL11C.GL_ONE, GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA,
                 GL14C.GL_CONSTANT_ALPHA, GL14C.GL_ONE_MINUS_CONSTANT_ALPHA -> dst;
            default -> -1;
        };
    }

    /**
     * The GL blend state the override uses for a requested state: {srcRgb, dstRgb, srcAlpha, dstAlpha, equationRgb},
     * always enabled, alpha equation ADD. Colour is the request (blending off becomes ONE, ZERO); alpha carries T.
     */
    public static int[] mapped(boolean blend, int src, int dst, int eq, int special) {
        if (!blend) {
            return new int[]{GL11C.GL_ONE, GL11C.GL_ZERO, GL11C.GL_ZERO, GL11C.GL_ZERO, GL14C.GL_FUNC_ADD};
        }
        int t = transmittanceFactor(dst);
        int dstA = special == SPECIAL_CROSSHAIR ? GL11C.GL_ZERO
                : special == SPECIAL_VIGNETTE ? GL11C.GL_ONE
                : t >= 0 ? t : GL11C.GL_ONE;
        return new int[]{src, dst, GL11C.GL_ZERO, dstA, eq};
    }

    private static boolean readsDst(int f) {
        return f == GL11C.GL_DST_COLOR || f == GL11C.GL_ONE_MINUS_DST_COLOR || f == GL11C.GL_DST_ALPHA
                || f == GL11C.GL_ONE_MINUS_DST_ALPHA || f == GL11C.GL_SRC_ALPHA_SATURATE;
    }

    private static boolean readsDstAlpha(int f) {
        return f == GL11C.GL_DST_ALPHA || f == GL11C.GL_ONE_MINUS_DST_ALPHA || f == GL11C.GL_SRC_ALPHA_SATURATE;
    }

    private static void apply() {
        boolean want = active && drawFbo == mainFbo && !offscreen();
        if (want) {
            int[] m = mapped(sBlend, sSrcRgb, sDstRgb, sEq, special);
            int srcRgb = m[0];
            int dstRgb = m[1];
            int dstA = m[3];
            int eq = m[4];
            if (!live || !enableKnown) {
                GL11C.glEnable(GL11C.GL_BLEND);
                enableKnown = true;
            }
            if (srcRgb != aSrcRgb || dstRgb != aDstRgb || GL11C.GL_ZERO != aSrcA || dstA != aDstA) {
                GL14C.glBlendFuncSeparate(srcRgb, dstRgb, GL11C.GL_ZERO, dstA);
                aSrcRgb = srcRgb;
                aDstRgb = dstRgb;
                aSrcA = GL11C.GL_ZERO;
                aDstA = dstA;
            }
            if (eq != aEq) {
                org.lwjgl.opengl.GL20C.glBlendEquationSeparate(eq, GL14C.GL_FUNC_ADD);
                aEq = eq;
            }
            // T follows every draw that writes colour, whatever the game asked for alpha.
            boolean writeT = sR || sG || sB;
            int mask = (sR ? 1 : 0) | (sG ? 2 : 0) | (sB ? 4 : 0) | (writeT ? 8 : 0);
            if (mask != aMask) {
                GL11C.glColorMask(sR, sG, sB, writeT);
                aMask = mask;
            }
            live = true;
        } else if (live) {
            restoreRequested();
            live = false;
        }
    }

    private static void restoreRequested() {
        if (sBlend) {
            GL11C.glEnable(GL11C.GL_BLEND);
        } else {
            GL11C.glDisable(GL11C.GL_BLEND);
        }
        GL14C.glBlendFuncSeparate(sSrcRgb, sDstRgb, sSrcA, sDstA);
        GL14C.glBlendEquation(sEq);
        GL11C.glColorMask(sR, sG, sB, sA);
        aSrcRgb = aDstRgb = aSrcA = aDstA = aEq = aMask = -1;
        enableKnown = false;
    }

    private static boolean offscreen() {
        // The GUI icon atlas binds its own target with raw GL while capturing.
        try {
            return ee.vance.antimatter.gui.IconAtlas.capturing;
        } catch (Throwable t) {
            return false;
        }
    }
}
