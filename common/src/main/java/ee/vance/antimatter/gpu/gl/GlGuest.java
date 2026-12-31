package ee.vance.antimatter.gpu.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.gpu.GuestState;
import ee.vance.antimatter.gpu.RenderTarget;
import ee.vance.antimatter.mixin.gpu.ShaderInstanceGpuAccessor;
import net.neoforged.neoforge.client.GlStateBackup;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL30C;

/**
 * The contract between Antimatter's GL backend and vanilla 1.21.1's renderer, which share one GL context.
 *
 * <p>Rule: after any Antimatter pass or copy, vanilla finds GL exactly as its own caches describe it. Achieved without
 * a single glGet in the normal case:
 * <ul>
 *   <li>Cached state (blend, depth, cull, polygon offset, logic op, stencil func/mask/op, scissor enable, color
 *       mask) is changed only through vanilla's own cached setters and put back from NeoForge's
 *       {@link GlStateBackup}, which reads those caches. Only values that changed reach GL.</li>
 *   <li>Viewport and active texture unit: read from vanilla's caches, restored through its setters.</li>
 *   <li>Texture bindings go through vanilla's cached setter, so its cache stays true (vanilla binds before use).</li>
 *   <li>Program: put back to the program vanilla's shader cache says is bound.</li>
 *   <li>Vertex array: unbound and vanilla's immediate-buffer cache invalidated, so its next draw rebinds.</li>
 *   <li>Framebuffers: vanilla does not cache them, so a shadow follows every {@code GlStateManager._glBindFramebuffer}
 *       (mixin) and every bind of ours. A periodic check (every 600th use) compares the shadow with GL. On a mismatch
 *       (a mod binding with raw GL,
 *       Distant Horizons does) it logs once and stops trusting what GL has bound: from then on every pass binds its
 *       targets without skipping and puts back what vanilla's callers believe is bound. No glGet per pass (on
 *       NVIDIA a state query can stall the driver).</li>
 *   <li>Blend equation (not cached by vanilla): set when a pipeline blends, put back to ADD (vanilla's universal
 *       assumption) after the pass.</li>
 * </ul>
 * Passes must run where vanilla holds no half-finished draw setup (between vanilla draws, never inside one).
 */
public final class GlGuest implements GuestState {
    // What vanilla (and every GlStateManager caller) believes is bound, and what really is bound right now.
    private static int vanillaDraw;
    private static int vanillaRead;
    private static int glDraw;
    private static int glRead;
    /** A mod binds framebuffers with raw GL: what GL has bound is unknown at a pass's start. */
    private static boolean foreign;
    private static final int UNKNOWN = -1;
    private static int sinceCheck;

    private final GlStateBackup backup = new GlStateBackup();
    private int savedVx;
    private int savedVy;
    private int savedVw;
    private int savedVh;
    private int savedActiveTexture;
    boolean blendEquationTouched;
    boolean vertexStateTouched;

    GlGuest() {
    }

    /** The draw framebuffer GlStateManager last bound, or -1 when a mod binds framebuffers with raw GL. */
    public static int vanillaDrawFramebuffer() {
        return foreign ? UNKNOWN : vanillaDraw;
    }

    /** Mixin hook: GlStateManager._glBindFramebuffer(target, framebuffer). */
    public static void onVanillaBind(int target, int fb) {
        if (target == GL30C.GL_FRAMEBUFFER) {
            vanillaDraw = vanillaRead = glDraw = glRead = fb;
        } else if (target == GL30C.GL_DRAW_FRAMEBUFFER) {
            vanillaDraw = glDraw = fb;
        } else if (target == GL30C.GL_READ_FRAMEBUFFER) {
            vanillaRead = glRead = fb;
        }
    }

    /** Before touching framebuffers: make sure the shadow is right (cheaply, see class comment). */
    void syncFramebuffers() {
        if (foreign) {
            // Whatever a raw bind left in GL: the pass's own binds go through unconditionally (tempDraw, tempRead and
            // the restore never skip an unknown binding), and the restore puts back vanilla's view.
            glDraw = UNKNOWN;
            glRead = UNKNOWN;
            return;
        }
        if (++sinceCheck >= 600) {
            sinceCheck = 0;
            int d = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
            int r = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
            if (d != glDraw || r != glRead) {
                if (!foreign) {
                    Log.info(String.format("GPU layer: framebuffer shadow was draw %d read %d, GL has draw %d read %d (a raw GL bind)%s",
                            glDraw, glRead, d, r, "; every pass binds without trusting GL's binding from now on"));
                }
                foreign = true;
                glDraw = d;
                glRead = r;
            }
        }
    }

    void tempDraw(int fb) {
        if (glDraw != fb) {
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, fb);
            glDraw = fb;
        }
    }

    void tempRead(int fb) {
        if (glRead != fb) {
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, fb);
            glRead = fb;
        }
    }

    /** Puts vanilla's framebuffer bindings back. */
    void restoreFramebuffers() {
        tempDraw(vanillaDraw);
        tempRead(vanillaRead);
    }

    /** Pass begin: remember what vanilla's caches say, so {@link #restorePass} can put it back. */
    void savePass() {
        RenderSystem.backupGlState(backup);
        savedVx = GlStateManager.Viewport.x();
        savedVy = GlStateManager.Viewport.y();
        savedVw = GlStateManager.Viewport.width();
        savedVh = GlStateManager.Viewport.height();
        savedActiveTexture = GlStateManager._getActiveTexture();
        blendEquationTouched = false;
        vertexStateTouched = false;
    }

    void restorePass() {
        if (blendEquationTouched) {
            GL14C.glBlendEquation(GL14C.GL_FUNC_ADD);
            blendEquationTouched = false;
        }
        if (vertexStateTouched) {
            GlStateManager._glBindVertexArray(0);
            GlStateManager._glBindBuffer(GL30C.GL_ARRAY_BUFFER, 0);
            BufferUploader.invalidate();
            vertexStateTouched = false;
        }
        restoreProgram();
        GlStateManager._activeTexture(savedActiveTexture);
        RenderSystem.restoreGlState(backup);
        GlStateManager._viewport(savedVx, savedVy, savedVw, savedVh);
        restoreFramebuffers();
    }

    /** The program vanilla's shader cache believes is bound. */
    static void restoreProgram() {
        int p = ShaderInstanceGpuAccessor.antimatter$lastProgramId();
        GlStateManager._glUseProgram(Math.max(p, 0));
    }

    // ---------------------------------------------------------------- GuestState

    @Override
    public void bind(RenderTarget target) {
        int fb = ((GlTarget) target).fbo();
        syncFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fb);
        vanillaDraw = vanillaRead = glDraw = glRead = fb;
    }

    @Override
    public void replaceWindowBinding(RenderTarget target) {
        int fb = ((GlTarget) target).fbo();
        syncFramebuffers();
        if (vanillaRead == 0) {
            vanillaRead = fb;
        }
        if (vanillaDraw == 0) {
            vanillaDraw = fb;
        }
        restoreFramebuffers();
    }

    @Override
    public boolean windowBoundForDraw() {
        return vanillaDraw == 0;
    }

    @Override
    public boolean drawsWhole(RenderTarget target) {
        syncFramebuffers();
        return !foreign && vanillaDraw == ((GlTarget) target).fbo() && !GlStateScissor.enabled()
                && GlStateManager.Viewport.x() == 0 && GlStateManager.Viewport.y() == 0
                && GlStateManager.Viewport.width() == target.width() && GlStateManager.Viewport.height() == target.height();
    }

    @Override
    public int boundTexture2D() {
        RenderSystem.assertOnRenderThread();
        return GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
    }

    @Override
    public void bindTexture2D(int texture) {
        GlStateManager._bindTexture(texture);
    }

    @Override
    public int nameOf(ee.vance.antimatter.gpu.GpuTexture texture) {
        return ((GlTexture) texture).id;
    }

    @Override
    public ee.vance.antimatter.gpu.GpuTexture borrowTexture2D(int name, ee.vance.antimatter.gpu.GpuFormat format, int width,
                                                              int height) {
        return GlTexture.borrow(name, format, width, height);
    }

    @Override
    public boolean srgbWrites() {
        return GL11C.glIsEnabled(GL30C.GL_FRAMEBUFFER_SRGB);
    }

    @Override
    public void bindArrayBuffer(ee.vance.antimatter.gpu.GpuBuffer buffer) {
        GlStateManager._glBindBuffer(GL30C.GL_ARRAY_BUFFER, ((GlBuffer) buffer).id);
    }

    @Override
    public void bindElementBuffer(ee.vance.antimatter.gpu.GpuBuffer buffer) {
        GlStateManager._glBindBuffer(GL30C.GL_ELEMENT_ARRAY_BUFFER, ((GlBuffer) buffer).id);
    }
}
