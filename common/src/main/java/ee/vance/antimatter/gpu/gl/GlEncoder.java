package ee.vance.antimatter.gpu.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import ee.vance.antimatter.gpu.CommandEncoder;
import ee.vance.antimatter.gpu.ComputePipeline;
import ee.vance.antimatter.gpu.GpuBuffer;
import ee.vance.antimatter.gpu.OcclusionQuery;
import ee.vance.antimatter.gpu.GpuFence;
import ee.vance.antimatter.gpu.RenderPass;
import ee.vance.antimatter.gpu.RenderTarget;
import ee.vance.antimatter.gpu.TimerPool;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL21C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;

import java.nio.ByteBuffer;

/** GL commands run immediately in the game's context; this class only adds the guest bookkeeping around them. */
final class GlEncoder implements CommandEncoder {
    private final GlGuest guest;
    private final GlPass pass;
    private GlCompute compute;

    GlEncoder(GlGuest guest) {
        this.guest = guest;
        this.pass = new GlPass(guest);
    }

    @Override
    public RenderPass beginPass(RenderTarget target) {
        GlTarget t = (GlTarget) target;
        return pass.begin(t, 0, 0, t.width(), t.height(), CLEAR_NONE, 0, 0, 0, 0, 1);
    }

    @Override
    public RenderPass beginPass(RenderTarget target, int x, int y, int w, int h, int clear, float r, float g, float b, float a,
                                float depth) {
        return pass.begin((GlTarget) target, x, y, w, h, clear, r, g, b, a, depth);
    }

    @Override
    public void copy(RenderTarget src, RenderTarget dst, int x, int y, int w, int h, int aspects) {
        copy(src, x, y, dst, x, y, w, h, aspects);
    }

    @Override
    public void copy(RenderTarget src, int srcX, int srcY, RenderTarget dst, int dstX, int dstY, int w, int h, int aspects) {
        guest.syncFramebuffers();
        // glBlitFramebuffer obeys the scissor test: off for the copy, back after (vanilla's cache, no query).
        boolean scissor = GlStateScissor.enabled();
        if (scissor) {
            GlStateManager._disableScissorTest();
        }
        guest.tempRead(((GlTarget) src).fbo());
        guest.tempDraw(((GlTarget) dst).fbo());
        int mask = ((aspects & ASPECT_COLOR) != 0 ? GL11C.GL_COLOR_BUFFER_BIT : 0)
                | ((aspects & ASPECT_DEPTH) != 0 ? GL11C.GL_DEPTH_BUFFER_BIT : 0)
                | ((aspects & ASPECT_STENCIL) != 0 ? GL11C.GL_STENCIL_BUFFER_BIT : 0);
        GL30C.glBlitFramebuffer(srcX, srcY, srcX + w, srcY + h, dstX, dstY, dstX + w, dstY + h, mask, GL11C.GL_NEAREST);
        if (scissor) {
            GlStateManager._enableScissorTest();
        }
        guest.restoreFramebuffers();
    }

    private static int format(int name) {
        GlStateManager._bindTexture(name);
        return GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_INTERNAL_FORMAT);
    }

    private boolean exact(GlTarget main, GlTarget kept) {
        if (kept.sourceColor != main.colorName() || kept.sourceDepth != main.depthName()) {
            kept.sourceColor = main.colorName();
            kept.sourceDepth = main.depthName();
            kept.identical = false;
            if (org.lwjgl.opengl.GL.getCapabilities().OpenGL43) {
                int old = guest.boundTexture2D();
                try {
                    kept.identical = format(kept.sourceColor) == format(kept.colorName())
                            && format(kept.sourceDepth) == format(kept.depthName());
                    ee.vance.antimatter.core.Log.info("Direct surface storage " + kept.identical);
                } finally {
                    guest.bindTexture2D(old);
                }
            }
        }
        return kept.identical;
    }

    @Override
    public void copySurface(RenderTarget src, RenderTarget dst, int rows, int aspects) {
        GlTarget a = (GlTarget) src;
        GlTarget b = (GlTarget) dst;
        if (!(a.kind == GlTarget.Kind.VANILLA && b.kind == GlTarget.Kind.OWNED && exact(a, b)
                || b.kind == GlTarget.Kind.VANILLA && a.kind == GlTarget.Kind.OWNED && exact(b, a))) {
            CommandEncoder.super.copySurface(src, dst, rows, aspects);
            return;
        }
        int type = GL11C.GL_TEXTURE_2D;
        if ((aspects & ASPECT_COLOR) != 0) {
            GL43C.glCopyImageSubData(a.colorName(), type, 0, 0, 0, 0,
                    b.colorName(), type, 0, 0, 0, 0, a.width(), rows, 1);
        }
        if ((aspects & ASPECT_DEPTH) != 0) {
            GL43C.glCopyImageSubData(a.depthName(), type, 0, 0, 0, 0,
                    b.depthName(), type, 0, 0, 0, 0, a.width(), rows, 1);
        }
    }

    @Override
    public void copyBuffer(GpuBuffer src, long srcOffset, GpuBuffer dst, long dstOffset, long size) {
        GL15C.glBindBuffer(org.lwjgl.opengl.GL31C.GL_COPY_READ_BUFFER, ((GlBuffer) src).id);
        GL15C.glBindBuffer(org.lwjgl.opengl.GL31C.GL_COPY_WRITE_BUFFER, ((GlBuffer) dst).id);
        org.lwjgl.opengl.GL31C.glCopyBufferSubData(org.lwjgl.opengl.GL31C.GL_COPY_READ_BUFFER,
                org.lwjgl.opengl.GL31C.GL_COPY_WRITE_BUFFER, srcOffset, dstOffset, size);
        GL15C.glBindBuffer(org.lwjgl.opengl.GL31C.GL_COPY_READ_BUFFER, 0);
        GL15C.glBindBuffer(org.lwjgl.opengl.GL31C.GL_COPY_WRITE_BUFFER, 0);
    }

    @Override
    public void writeTexture(ee.vance.antimatter.gpu.GpuTexture dst, ByteBuffer data, int x, int y, int w, int h) {
        ((GlTexture) dst).write(data, x, y, w, h);
    }

    @Override
    public void readPixels(RenderTarget src, int x, int y, int w, int h, GpuBuffer dst, long offset) {
        guest.syncFramebuffers();
        guest.tempRead(((GlTarget) src).fbo());
        GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, ((GlBuffer) dst).id);
        GL11C.glPixelStorei(GL11C.GL_PACK_ALIGNMENT, 4);
        GL11C.glReadPixels(x, y, w, h, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, offset);
        GL15C.glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, 0);
        guest.restoreFramebuffers();
    }

    @Override
    public void writeBuffer(GpuBuffer dst, long offset, ByteBuffer data) {
        ((GlBuffer) dst).write(offset, data);
    }

    @Override
    public void signal(GpuFence fence) {
        ((GlFence) fence).arm();
    }

    @Override
    public void beginConditional(OcclusionQuery query, boolean inverted) {
        org.lwjgl.opengl.GL30C.glBeginConditionalRender(((GlOcclusionQuery) query).id,
                inverted ? org.lwjgl.opengl.GL45C.GL_QUERY_WAIT_INVERTED : org.lwjgl.opengl.GL30C.GL_QUERY_WAIT);
    }

    @Override
    public void endConditional() {
        org.lwjgl.opengl.GL30C.glEndConditionalRender();
    }

    @Override
    public void writeTimestamp(TimerPool pool, int index) {
        ((GlTimerPool) pool).write(index);
    }

    @Override
    public void bindCompute(ComputePipeline pipeline) {
        compute = (GlCompute) pipeline;
        GlStateManager._glUseProgram(compute.program);
    }

    @Override
    public void setStorageBuffer(int slot, GpuBuffer buffer, long offset, long size) {
        GL30C.glBindBufferRange(GL43C.GL_SHADER_STORAGE_BUFFER, compute.slotBinding[slot], ((GlBuffer) buffer).id, offset, size);
    }

    @Override
    public void setComputeUniformBuffer(int slot, GpuBuffer buffer, long offset, long size) {
        GL30C.glBindBufferRange(org.lwjgl.opengl.GL31C.GL_UNIFORM_BUFFER, compute.slotBinding[slot], ((GlBuffer) buffer).id, offset, size);
    }

    @Override
    public void dispatch(int x, int y, int z) {
        GL43C.glDispatchCompute(x, y, z);
        GlGuest.restoreProgram();
    }

    @Override
    public void computeBarrier() {
        GL42C.glMemoryBarrier(GL42C.GL_COMMAND_BARRIER_BIT | GL42C.GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT
                | GL42C.GL_ELEMENT_ARRAY_BARRIER_BIT | GL42C.GL_UNIFORM_BARRIER_BIT | GL43C.GL_SHADER_STORAGE_BARRIER_BIT
                | GL42C.GL_BUFFER_UPDATE_BARRIER_BIT);
    }

    @Override
    public void finish() {
        GL11C.glFinish();
    }
}
