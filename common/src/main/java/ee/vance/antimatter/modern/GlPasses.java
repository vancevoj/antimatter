package ee.vance.antimatter.modern;

import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlDevice;
import com.mojang.renderpearl.backend.opengl.GlRenderPass;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.backend.opengl.GlTextureView;
import com.mojang.renderpearl.util.ScissorState;
import org.joml.Vector4fc;
import org.lwjgl.opengl.GL33C;

import java.util.List;

/**
 * Pictures on OpenGL. To change the picture that is drawn into is one of the dearest things there: NVIDIA's driver takes
 * several microseconds for each. The game changes it up to ten times for one pass (every clear through a framebuffer of
 * its own, then none, then the real one, then none again, and reading and drawing apart each time). Here a pass takes one.
 */
public final class GlPasses {
    private static final float[] four = new float[4], one = new float[1];
    private static final int[] number = new int[1];
    /** The framebuffer of the last pass and the depth texture in it: a clear of that depth needs no other framebuffer. */
    private static int lastFrame;
    private static GlTexture lastDepth;

    private GlPasses() {
    }

    private static boolean contains(RenderPassLayout.Subpass s, int attachment) {
        if (s.depthStencilAttachment() == attachment) return true;
        for (int i = 0; i < s.colorAttachments().size(); i++) if (s.colorAttachments().getByte(i) == attachment) return true;
        return false;
    }

    /** The game's createRenderPass; null: this one the game does itself. */
    public static RenderPassBackend begin(GlCommandEncoder e, RenderPassDescriptor d) {
        List<RenderPassDescriptor.Attachment> all = d.attachments();
        RenderPassLayout.Subpass first = d.layout().subpass(0);
        // Everything that is cleared must be in the first part of the pass.
        for (int i = 0; i < all.size(); i++) if (all.get(i).clearValue() != null && !contains(first, i)) return null;
        GlDevice device = e.device;
        GlStateManager state = e.stateManager;
        device.ensureCurrent();
        GlLean.pass();
        device.debugLabels().pushDebugGroup(d.label());
        state._depthMask(true);
        state._colorMask(15);
        GL33C.glStencilMask(-1);
        GpuTextureView size = all.getFirst().textureView();
        GL33C.glViewport(0, 0, size.getWidth(0), size.getHeight(0));
        var area = d.renderArea();
        state._enableScissorTest();
        GL33C.glScissor(area.x(), area.y(), area.width(), area.height());
        e.renderPassAttachments.clear();
        for (int i = 0; i < all.size(); i++) e.renderPassAttachments.add((GlTextureView) all.get(i).textureView());
        e.beginSubpass(d.layout(), 0);
        for (int i = 0; i < first.colorAttachments().size(); i++) {
            int a = first.colorAttachments().getByte(i);
            if (a < 0 || all.get(a).clearValue() == null) continue;
            Vector4fc c = all.get(a).clearValue().color();
            four[0] = c.x();
            four[1] = c.y();
            four[2] = c.z();
            four[3] = c.w();
            GL33C.glClearBufferfv(GL33C.GL_COLOR, i, four);
        }
        int a = first.depthStencilAttachment();
        if (a >= 0 && all.get(a).clearValue() != null) {
            var format = all.get(a).textureView().texture().getFormat();
            if (format.hasDepthAspect()) {
                one[0] = all.get(a).clearValue().depth();
                GL33C.glClearBufferfv(GL33C.GL_DEPTH, 0, one);
            }
            if (format.hasStencilAspect()) {
                number[0] = all.get(a).clearValue().stencil();
                GL33C.glClearBufferiv(GL33C.GL_STENCIL, 0, number);
            }
        }
        lastFrame = state.getFrameBuffer(GL33C.GL_DRAW_FRAMEBUFFER);
        lastDepth = a >= 0 && all.get(a).textureView() instanceof GlTextureView v && v.baseMipLevel() == 0 ? v.texture() : null;
        ScissorState scissor = new ScissorState();
        scissor.enable(area.x(), area.y(), area.width(), area.height());
        return new GlRenderPass(e, device, scissor, d.layout());
    }

    /** Clears one picture outside of a pass, all of its sizes. */
    public static void clear(GlCommandEncoder e, GlTexture color, Vector4fc to, GlTexture depth, double far) {
        GlStateManager state = e.stateManager;
        e.device.ensureCurrent();
        state._disableScissorTest();
        if (color != null) {
            GL33C.glClearColor(to.x(), to.y(), to.z(), to.w());
            state._colorMask(15);
        }
        if (depth != null) {
            state._depthMask(true);
            if (color == null && depth == lastDepth && depth.getMipLevels() == 1 && !depth.isClosed() && state.getFrameBuffer(GL33C.GL_DRAW_FRAMEBUFFER) == lastFrame && lastFrame != 0) {
                one[0] = (float) far;
                GL33C.glClearBufferfv(GL33C.GL_DEPTH, 0, one);
                return;
            }
            GL33C.glClearDepth(far);
        }
        lastFrame = 0;
        for (int i = 0, n = (color != null ? color : depth).getMipLevels(); i < n; i++) {
            state._glBindFramebuffer(GL33C.GL_FRAMEBUFFER, e.device.frameBufferCache().getFbo(e.device.directStateAccess(), color == null ? List.of() : List.of(color), depth, i));
            GL33C.glDrawBuffer(color == null ? GL33C.GL_NONE : GL33C.GL_COLOR_ATTACHMENT0);
            GlStateManager._clear((color == null ? 0 : GL33C.GL_COLOR_BUFFER_BIT) | (depth == null ? 0 : GL33C.GL_DEPTH_BUFFER_BIT));
        }
    }

    /** The finished picture goes to the window. */
    public static void present(GlCommandEncoder e, long window, GpuTextureView view, int width, int height) {
        e.device.makeCurrent(window);
        GlStateManager state = e.stateManager;
        int y = Math.max(0, height - view.getHeight(0)), w = Math.min(width, view.getWidth(0)), h = Math.min(height, view.getHeight(0));
        state._disableScissorTest();
        state._colorMask(15);
        int from = e.device.frameBufferCache().getFbo(e.device.directStateAccess(), List.of((GlTextureView) view), null);
        state._glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, from);
        state._glBindFramebuffer(GL33C.GL_DRAW_FRAMEBUFFER, 0);
        GL33C.glBlitFramebuffer(0, 0, w, h, 0, y, w, h + y, GL33C.GL_COLOR_BUFFER_BIT, GL33C.GL_NEAREST);
        // Recorders and overlays look at the window's own framebuffer.
        state._glBindFramebuffer(GL33C.GL_READ_FRAMEBUFFER, 0);
    }
}
