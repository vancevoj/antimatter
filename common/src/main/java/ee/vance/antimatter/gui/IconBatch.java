package ee.vance.antimatter.gui;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.GlStateBackup;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.function.Supplier;

/**
 * Icons queued as textured quads, one draw per atlas page.
 *
 * <p>Order is exact: the queue is drawn before any other draw, framebuffer, viewport, scissor box or clear change
 * (see the gui mixins), so every icon lands between the same neighbours as vanilla's per-item draw. The state the
 * icons draw with is the state at queue time for everything vanilla's item render types leave alone (masks, stencil,
 * polygon offset, logic op, scissor), plus depth test LEQUAL like the item render types.
 *
 * <p>Pixels: the fragment shader fetches the cell texel for gl_FragCoord (integer addressing, no filtering) and
 * writes the captured depth shifted by the z difference between capture and draw, so later depth-tested GUI draws see
 * the same depth as after a vanilla item.
 */
public final class IconBatch {
    private static final ArrayList<AtlasPage> DIRTY = new ArrayList<>();
    private static final GlStateBackup AMBIENT = new GlStateBackup();
    private static final GlStateBackup PROBE = new GlStateBackup();
    private static final GlStateBackup SAVED = new GlStateBackup();
    private static final ShaderBox PREV_SHADER = new ShaderBox();
    private static final Supplier<ShaderInstance> ICON_SHADER = () -> GuiSetup.iconShader;

    static int pending;
    private static float batchDepthOrigin;
    private static AtlasPage lastPage;
    private static boolean flushing;

    private IconBatch() {
    }

    private static final class ShaderBox implements Supplier<ShaderInstance> {
        ShaderInstance value;

        @Override
        public ShaderInstance get() {
            return value;
        }
    }

    public static boolean pending() {
        return pending > 0;
    }

    /** Starts or continues the batch; flushes first when the ambient state differs from the batch's. */
    static void prepare(float depthOrigin, AtlasPage page) {
        // HUD sprites queued earlier draw first: the two queues never hold work at the same time
        ee.vance.antimatter.hud.SpriteBatch.flush();
        if (pending > 0) {
            RenderSystem.backupGlState(PROBE);
            // a page switch ends the batch too: draws stay in queue order even where icons overlap
            if (page != lastPage || !sameAmbient(PROBE, AMBIENT) || depthOrigin != batchDepthOrigin) {
                flush(false);
            }
        }
        lastPage = page;
        if (pending == 0) {
            RenderSystem.backupGlState(AMBIENT);
            batchDepthOrigin = depthOrigin;
        }
    }

    /** Window-space rectangle [x0, x1) x [y0, y1) in framebuffer pixels (GL convention), z in NDC, cell texel offset. */
    static void add(AtlasPage page, int x0, int y0, int x1, int y1, int fbW, int fbH, float ndcZ, int offX, int offY) {
        if (page.builder == null) {
            DIRTY.add(page);
        }
        BufferBuilder b = page.builder();
        float l = 2f * x0 / fbW - 1f;
        float r = 2f * x1 / fbW - 1f;
        float bo = 2f * y0 / fbH - 1f;
        float t = 2f * y1 / fbH - 1f;
        b.addVertex(l, bo, ndcZ).setUv(offX, offY);
        b.addVertex(r, bo, ndcZ).setUv(offX, offY);
        b.addVertex(r, t, ndcZ).setUv(offX, offY);
        b.addVertex(l, t, ndcZ).setUv(offX, offY);
        pending++;
    }

    static boolean sameAmbientAsBatch(GlStateBackup probe) {
        return pending == 0 || sameAmbient(probe, AMBIENT);
    }

    private static boolean sameAmbient(GlStateBackup a, GlStateBackup b) {
        return a.depthMask == b.depthMask
                && a.polyOffsetFillEnabled == b.polyOffsetFillEnabled && a.polyOffsetFactor == b.polyOffsetFactor
                && a.polyOffsetUnits == b.polyOffsetUnits
                && a.colorLogicEnabled == b.colorLogicEnabled && a.colorLogicOp == b.colorLogicOp
                && a.stencilFuncFunc == b.stencilFuncFunc && a.stencilFuncRef == b.stencilFuncRef
                && a.stencilFuncMask == b.stencilFuncMask && a.stencilMask == b.stencilMask && a.stencilFail == b.stencilFail
                && a.stencilZFail == b.stencilZFail && a.stencilZPass == b.stencilZPass
                && a.scissorEnabled == b.scissorEnabled
                && a.colorMaskRed == b.colorMaskRed && a.colorMaskGreen == b.colorMaskGreen
                && a.colorMaskBlue == b.colorMaskBlue && a.colorMaskAlpha == b.colorMaskAlpha;
    }

    /**
     * Draws everything queued. {@code deep}: the caller is about to draw with its own program, vertex array and texture
     * bindings already set (VertexBuffer.draw, BufferUploader.draw), so those are restored too.
     */
    public static void flush(boolean deep) {
        if (pending == 0 || flushing || IconAtlas.capturing) {
            return;
        }
        flushing = true;
        try {
            ShaderInstance shader = GuiSetup.iconShader;
            if (shader == null) {
                drop();
                return;
            }
            RenderSystem.backupGlState(SAVED);
            ShaderInstance prevShader = RenderSystem.getShader();
            int prevTex0 = RenderSystem.getShaderTexture(0);
            int prevTex1 = RenderSystem.getShaderTexture(1);
            int prevTex2 = RenderSystem.getShaderTexture(2);
            int prevActive = GlStateManager._getActiveTexture();
            int prevProgram = 0;
            int prevVao = 0;
            int prevArray = 0;
            int prevUnit0 = 0;
            int prevUnit1 = 0;
            if (deep) {
                prevProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
                prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
                prevArray = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                prevUnit0 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                GlStateManager._activeTexture(GL13.GL_TEXTURE1);
                prevUnit1 = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
                GlStateManager._activeTexture(prevActive);
            }

            RenderSystem.restoreGlState(AMBIENT);
            RenderSystem.disableBlend();
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.setShader(ICON_SHADER);
            if (GuiSetup.depthOrigin != null) {
                GuiSetup.depthOrigin.set(batchDepthOrigin);
            }
            for (AtlasPage page : DIRTY) {
                BufferBuilder b = page.builder;
                page.builder = null;
                MeshData mesh = b == null ? null : b.build();
                if (mesh != null && !page.dead) {
                    RenderSystem.setShaderTexture(0, page.colorTex);
                    RenderSystem.setShaderTexture(1, page.depthTex);
                    BufferUploader.drawWithShader(mesh);
                    GuiStats.draws++;
                    GuiStats.frameDraws++;
                } else if (mesh != null) {
                    mesh.close();
                }
            }
            DIRTY.clear();
            pending = 0;
            GuiStats.flushes++;
            // item decorations deferred behind these icons come next, still before whatever triggered the flush
            if (IconDecorations.pending()) {
                IconDecorations.drawDeferred();
                GuiStats.decorationFlushes++;
            } else {
                IconDecorations.clear();
            }

            RenderSystem.restoreGlState(SAVED);
            PREV_SHADER.value = prevShader;
            RenderSystem.setShader(PREV_SHADER);
            PREV_SHADER.value = null;
            RenderSystem.setShaderTexture(0, prevTex0);
            RenderSystem.setShaderTexture(1, prevTex1);
            RenderSystem.setShaderTexture(2, prevTex2);
            if (deep) {
                GlStateManager._activeTexture(GL13.GL_TEXTURE0);
                GlStateManager._bindTexture(prevUnit0);
                GlStateManager._activeTexture(GL13.GL_TEXTURE1);
                GlStateManager._bindTexture(prevUnit1);
                GlStateManager._glUseProgram(prevProgram);
                BufferUploader.invalidate();
                GlStateManager._glBindVertexArray(prevVao);
                GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArray);
            }
            GlStateManager._activeTexture(prevActive);
        } finally {
            flushing = false;
        }
    }

    /** Throws the queue away (atlas reset or failure). */
    static void drop() {
        for (AtlasPage page : DIRTY) {
            BufferBuilder b = page.builder;
            page.builder = null;
            if (b != null) {
                MeshData mesh = b.build();
                if (mesh != null) {
                    mesh.close();
                }
            }
        }
        DIRTY.clear();
        pending = 0;
        IconDecorations.clear();
    }
}
