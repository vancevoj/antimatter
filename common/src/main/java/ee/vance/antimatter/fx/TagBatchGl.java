package ee.vance.antimatter.fx;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.neoforge.client.GlStateBackup;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

import java.util.Arrays;
import java.util.function.Supplier;

/**
 * The GL backend of name tag batching: every raw GL call and every piece of render state it reads or restores lives
 * here, so {@link TagBatch} itself is API-neutral (portability rule: the 26.x port swaps this class).
 *
 * <p>What the run needs from the backend: the state vanilla's batch draws would see (matrices, vertex sorting, shader
 * colour, fog, the fixed-function GL state that render types do not set), taken at the first taken batch and compared
 * at each later one; drawing the merged batches under that state and handing back the state of now; the view
 * projection and viewport for the tag rectangles; and, at a barrier where the caller has already bound its own program,
 * vertex array and textures, saving and restoring those bindings around the run's draws.
 *
 * <p>Vulkan mapping (notes): the state snapshot becomes the pipeline and dynamic state of the merged draw (text
 * pipelines in 26.x carry blend and depth state themselves); barriers become the points where a render pass or command
 * encoder is used by anyone else; saving bindings is not needed with explicit command buffers.
 */
final class TagBatchGl {
    private static final Matrix4f MODEL_VIEW = new Matrix4f();
    private static final Matrix4f PROJECTION = new Matrix4f();
    private static final Matrix4f TEXTURE = new Matrix4f();
    private static VertexSorting sorting;
    private static final float[] COLOR = new float[4];
    private static final float[] FOG = new float[4];
    private static float fogStart;
    private static float fogEnd;
    private static FogShape fogShape;
    private static final GlStateBackup GL = new GlStateBackup();
    private static final GlStateBackup GL_NOW = new GlStateBackup();
    private static final GlStateBackup GL_SAVE = new GlStateBackup();

    private TagBatchGl() {
    }

    static void snapshot() {
        MODEL_VIEW.set(RenderSystem.getModelViewMatrix());
        PROJECTION.set(RenderSystem.getProjectionMatrix());
        TEXTURE.set(RenderSystem.getTextureMatrix());
        sorting = RenderSystem.getVertexSorting();
        System.arraycopy(RenderSystem.getShaderColor(), 0, COLOR, 0, 4);
        System.arraycopy(RenderSystem.getShaderFogColor(), 0, FOG, 0, 4);
        fogStart = RenderSystem.getShaderFogStart();
        fogEnd = RenderSystem.getShaderFogEnd();
        fogShape = RenderSystem.getShaderFogShape();
        RenderSystem.backupGlState(GL);
    }

    static VertexSorting sorting() {
        return sorting;
    }

    static boolean same() {
        if (!MODEL_VIEW.equals(RenderSystem.getModelViewMatrix()) || !PROJECTION.equals(RenderSystem.getProjectionMatrix())
                || !TEXTURE.equals(RenderSystem.getTextureMatrix()) || sorting != RenderSystem.getVertexSorting()
                || !Arrays.equals(COLOR, RenderSystem.getShaderColor()) || !Arrays.equals(FOG, RenderSystem.getShaderFogColor())
                || fogStart != RenderSystem.getShaderFogStart() || fogEnd != RenderSystem.getShaderFogEnd() || fogShape != RenderSystem.getShaderFogShape()) {
            return false;
        }
        RenderSystem.backupGlState(GL_NOW);
        return sameGl(GL, GL_NOW);
    }

    /** Runs {@code draws} under the snapshot's state, then puts the current state back. */
    static void drawWithSnapshot(Runnable draws) {
        RenderSystem.backupGlState(GL_SAVE);
        Matrix4f mv = new Matrix4f(RenderSystem.getModelViewMatrix());
        Matrix4f proj = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting sortNow = RenderSystem.getVertexSorting();
        float[] colorNow = RenderSystem.getShaderColor().clone();
        float[] fogNow = RenderSystem.getShaderFogColor().clone();
        float fogStartNow = RenderSystem.getShaderFogStart();
        float fogEndNow = RenderSystem.getShaderFogEnd();
        FogShape fogShapeNow = RenderSystem.getShaderFogShape();
        ShaderInstance shaderNow = RenderSystem.getShader();
        int tex0 = RenderSystem.getShaderTexture(0);
        int tex2 = RenderSystem.getShaderTexture(2);
        int active = GlStateManager._getActiveTexture();
        boolean restoreMatrices = !mv.equals(MODEL_VIEW) || !proj.equals(PROJECTION) || sortNow != sorting;
        try {
            RenderSystem.restoreGlState(GL);
            if (restoreMatrices) {
                RenderSystem.getModelViewStack().pushPose();
                RenderSystem.getModelViewStack().last().pose().set(MODEL_VIEW);
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(PROJECTION, sorting);
            }
            RenderSystem.setShaderColor(COLOR[0], COLOR[1], COLOR[2], COLOR[3]);
            RenderSystem.setShaderFogColor(FOG[0], FOG[1], FOG[2], FOG[3]);
            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.setShaderFogShape(fogShape);
            draws.run();
        } finally {
            if (restoreMatrices) {
                RenderSystem.getModelViewStack().popPose();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(proj, sortNow);
            }
            RenderSystem.setShaderColor(colorNow[0], colorNow[1], colorNow[2], colorNow[3]);
            RenderSystem.setShaderFogColor(fogNow[0], fogNow[1], fogNow[2], fogNow[3]);
            RenderSystem.setShaderFogStart(fogStartNow);
            RenderSystem.setShaderFogEnd(fogEndNow);
            RenderSystem.setShaderFogShape(fogShapeNow);
            RenderSystem.restoreGlState(GL_SAVE);
            ShaderHolder.restore(shaderNow);
            RenderSystem.setShaderTexture(0, tex0);
            RenderSystem.setShaderTexture(2, tex2);
            GlStateManager._activeTexture(active);
        }
    }

    static Matrix4f viewProjection(Matrix4f dest) {
        return dest.set(RenderSystem.getProjectionMatrix()).mul(RenderSystem.getModelViewMatrix());
    }

    static float viewportWidth() {
        return GlStateManager.Viewport.width();
    }

    static float viewportHeight() {
        return GlStateManager.Viewport.height();
    }

    /** Program, vertex array, array buffer and texture units 0 to 2 as bound right now. */
    record Bindings(int program, int vao, int array, int active, int[] units) {
    }

    static Bindings saveBindings() {
        int program = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int vao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int array = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int active = GlStateManager._getActiveTexture();
        int[] units = new int[3];
        for (int u = 0; u < 3; u++) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + u);
            units[u] = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        }
        GlStateManager._activeTexture(active);
        return new Bindings(program, vao, array, active, units);
    }

    static void restoreBindings(Bindings b) {
        for (int u = 0; u < 3; u++) {
            GlStateManager._activeTexture(GL13.GL_TEXTURE0 + u);
            GlStateManager._bindTexture(b.units()[u]);
        }
        GlStateManager._activeTexture(b.active());
        GlStateManager._glUseProgram(b.program());
        BufferUploader.invalidate();
        GlStateManager._glBindVertexArray(b.vao());
        GlStateManager._glBindBuffer(GL15.GL_ARRAY_BUFFER, b.array());
    }

    private static boolean sameGl(GlStateBackup a, GlStateBackup b) {
        return a.blendEnabled == b.blendEnabled && a.blendSrcRgb == b.blendSrcRgb && a.blendDestRgb == b.blendDestRgb
                && a.blendSrcAlpha == b.blendSrcAlpha && a.blendDestAlpha == b.blendDestAlpha && a.depthEnabled == b.depthEnabled
                && a.depthMask == b.depthMask && a.depthFunc == b.depthFunc && a.cullEnabled == b.cullEnabled
                && a.polyOffsetFillEnabled == b.polyOffsetFillEnabled && a.polyOffsetLineEnabled == b.polyOffsetLineEnabled
                && a.polyOffsetFactor == b.polyOffsetFactor && a.polyOffsetUnits == b.polyOffsetUnits
                && a.colorLogicEnabled == b.colorLogicEnabled && a.colorLogicOp == b.colorLogicOp
                && a.stencilFuncFunc == b.stencilFuncFunc && a.stencilFuncRef == b.stencilFuncRef && a.stencilFuncMask == b.stencilFuncMask
                && a.stencilMask == b.stencilMask && a.stencilFail == b.stencilFail && a.stencilZFail == b.stencilZFail
                && a.stencilZPass == b.stencilZPass && a.scissorEnabled == b.scissorEnabled && a.colorMaskRed == b.colorMaskRed
                && a.colorMaskGreen == b.colorMaskGreen && a.colorMaskBlue == b.colorMaskBlue && a.colorMaskAlpha == b.colorMaskAlpha;
    }

    /** RenderSystem.setShader takes a supplier; hands back the shader that was set before the run's draws. */
    private static final class ShaderHolder implements Supplier<ShaderInstance> {
        private static final ShaderHolder INSTANCE = new ShaderHolder();
        private ShaderInstance value;

        @Override
        public ShaderInstance get() {
            return value;
        }

        static void restore(ShaderInstance s) {
            INSTANCE.value = s;
            RenderSystem.setShader(INSTANCE);
            INSTANCE.value = null;
        }
    }
}
