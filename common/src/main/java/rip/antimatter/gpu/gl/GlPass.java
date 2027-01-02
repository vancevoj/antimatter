package rip.antimatter.gpu.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import rip.antimatter.gpu.GpuBuffer;
import rip.antimatter.gpu.GpuTexture;
import rip.antimatter.gpu.MultiDraw;
import rip.antimatter.gpu.OcclusionQuery;
import rip.antimatter.gpu.Pipeline;
import rip.antimatter.gpu.PipelineDesc;
import rip.antimatter.gpu.RenderPass;
import rip.antimatter.gpu.TimerPool;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL40C;
import org.lwjgl.opengl.GL43C;

/**
 * The one GL render pass object, reused for every pass (no allocation). State changes go through vanilla's cached
 * setters where vanilla caches, so redundant changes cost nothing and {@link GlGuest} can put everything back.
 */
final class GlPass implements RenderPass {
    private final GlGuest guest;
    private final float[] clearColor = new float[4];
    private final float[] clearDepth = new float[1];
    private boolean open;
    private GlPipeline pipeline;
    private int indexType = GL11C.GL_UNSIGNED_INT;
    private int indexBytes = 4;
    private boolean indirectBound;

    GlPass(GlGuest guest) {
        this.guest = guest;
    }

    GlPass begin(GlTarget target, int x, int y, int w, int h, int clear, float r, float g, float b, float a, float depth) {
        if (open) {
            throw new IllegalStateException("a render pass is already open");
        }
        open = true;
        pipeline = null;
        indirectBound = false;
        guest.savePass();
        guest.syncFramebuffers();
        guest.tempDraw(target.fbo());
        GlStateManager._viewport(x, y, w, h);
        if (x == 0 && y == 0 && w == target.width() && h == target.height()) {
            GlStateManager._disableScissorTest();
        } else {
            GlStateManager._enableScissorTest();
            GlStateManager._scissorBox(x, y, w, h);
        }
        if ((clear & rip.antimatter.gpu.CommandEncoder.CLEAR_COLOR) != 0) {
            GlStateManager._colorMask(true, true, true, true);
            clearColor[0] = r;
            clearColor[1] = g;
            clearColor[2] = b;
            clearColor[3] = a;
            GL30C.glClearBufferfv(GL11C.GL_COLOR, 0, clearColor);
        }
        if ((clear & rip.antimatter.gpu.CommandEncoder.CLEAR_DEPTH) != 0) {
            GlStateManager._depthMask(true);
            clearDepth[0] = depth;
            GL30C.glClearBufferfv(GL11C.GL_DEPTH, 0, clearDepth);
        }
        if ((clear & rip.antimatter.gpu.CommandEncoder.CLEAR_STENCIL) != 0) {
            GL30C.glClearBufferiv(GL11C.GL_STENCIL, 0, new int[]{0});
        }
        return this;
    }

    @Override
    public void setPipeline(Pipeline p) {
        GlPipeline gp = (GlPipeline) p;
        if (gp == pipeline) {
            return;
        }
        pipeline = gp;
        GlStateManager._glUseProgram(gp.program);
        GlStateManager._glBindVertexArray(gp.vao);
        guest.vertexStateTouched = true;
        if (gp.desc.numbered()) {
            if (!gp.attribsEnabled) gp.number();
            GL30C.glVertexAttribI1i(1, 0);
        }
        if (gp.blend) {
            GlStateManager._enableBlend();
            GlStateManager._blendFuncSeparate(gp.srcRgb, gp.dstRgb, gp.srcAlpha, gp.dstAlpha);
            GL20C.glBlendEquationSeparate(gp.eqRgb, gp.eqAlpha);
            guest.blendEquationTouched = true;
        } else {
            GlStateManager._disableBlend();
        }
        if (gp.depthTest) {
            GlStateManager._enableDepthTest();
            GlStateManager._depthFunc(gp.depthFunc);
        } else {
            GlStateManager._disableDepthTest();
        }
        GlStateManager._depthMask(gp.depthWrite);
        if (gp.cull) {
            GlStateManager._enableCull();
        } else {
            GlStateManager._disableCull();
        }
        if (gp.offset) {
            GlStateManager._enablePolygonOffset();
            GlStateManager._polygonOffset(gp.desc.offsetFactor(), gp.desc.offsetUnits());
        } else {
            GlStateManager._disablePolygonOffset();
        }
        GlStateManager._disableColorLogicOp();
        GlStateManager._colorMask(gp.red, gp.green, gp.blue, gp.alpha);
    }

    @Override
    public void setVertexBuffer(GpuBuffer buffer, long offset) {
        GlPipeline p = pipeline;
        GlBuffer b = (GlBuffer) buffer;
        if (p.boundVertexBuffer == b && p.boundVertexOffset == offset) {
            return;
        }
        GlStateManager._glBindBuffer(GL15C.GL_ARRAY_BUFFER, b.id);
        PipelineDesc d = p.desc;
        for (PipelineDesc.Attrib a : d.attribs()) {
            if (!p.attribsEnabled) {
                GL20C.glEnableVertexAttribArray(a.location());
            }
            PipelineDesc.VertexFormat f = a.format();
            int type = switch (f) {
                case FLOAT1, FLOAT2, FLOAT3, FLOAT4 -> GL11C.GL_FLOAT;
                case UBYTE4_NORM, UBYTE1_INT, UBYTE2_INT -> GL11C.GL_UNSIGNED_BYTE;
                case BYTE3_NORM -> GL11C.GL_BYTE;
                case SHORT2_INT -> GL11C.GL_SHORT;
                case UINT1 -> GL11C.GL_UNSIGNED_INT;
            };
            if (f.integer) {
                GL30C.glVertexAttribIPointer(a.location(), f.components, type, d.stride(), offset + a.offset());
            } else {
                GL20C.glVertexAttribPointer(a.location(), f.components, type, f.normalized, d.stride(), offset + a.offset());
            }
        }
        p.attribsEnabled = true;
        p.boundVertexBuffer = b;
        p.boundVertexOffset = offset;
    }

    @Override
    public void setIndexBuffer(GpuBuffer buffer, IndexType type) {
        GlBuffer b = (GlBuffer) buffer;
        indexType = type == IndexType.U16 ? GL11C.GL_UNSIGNED_SHORT : GL11C.GL_UNSIGNED_INT;
        indexBytes = type.bytes;
        if (pipeline.boundIndexBuffer != b) {
            GL15C.glBindBuffer(GL15C.GL_ELEMENT_ARRAY_BUFFER, b.id); // VAO state of our own vertex array
            pipeline.boundIndexBuffer = b;
        }
    }

    @Override
    public void setUniformBuffer(int slot, GpuBuffer buffer, long offset, long size) {
        GL30C.glBindBufferRange(org.lwjgl.opengl.GL31C.GL_UNIFORM_BUFFER, pipeline.slotUnit[slot], ((GlBuffer) buffer).id, offset, size);
    }

    @Override
    public void setTexture(int slot, GpuTexture texture, Sampler sampler) {
        GlTexture t = (GlTexture) texture;
        GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + pipeline.slotUnit[slot]);
        GlStateManager._bindTexture(t.id);
        t.applySampler(sampler);
    }

    @Override
    public void setTexelBuffer(int slot, GpuBuffer buffer, PipelineDesc.TexelFormat format) {
        // GL_TEXTURE_BUFFER is a target vanilla never uses: binding it leaves vanilla's 2D bindings alone.
        GlStateManager._activeTexture(GL13C.GL_TEXTURE0 + pipeline.slotUnit[slot]);
        org.lwjgl.opengl.GL11C.glBindTexture(org.lwjgl.opengl.GL31C.GL_TEXTURE_BUFFER, ((GlBuffer) buffer).texelView(format));
    }

    @Override
    public void setViewport(int x, int y, int w, int h) {
        GlStateManager._viewport(x, y, w, h);
    }

    @Override
    public void setScissor(int x, int y, int w, int h) {
        GlStateManager._enableScissorTest();
        GlStateManager._scissorBox(x, y, w, h);
    }

    @Override
    public void clearScissor() {
        GlStateManager._disableScissorTest();
    }

    @Override
    public void draw(int firstVertex, int vertexCount) {
        GL11C.glDrawArrays(pipeline.mode, firstVertex, vertexCount);
    }

    @Override
    public void drawIndexed(int indexCount, int firstIndex, int baseVertex) {
        if (pipeline.desc.numbered()) {
            GL30C.glVertexAttribI1i(1, baseVertex);
            GL11C.glDrawElements(pipeline.mode, indexCount, indexType, (long) firstIndex * indexBytes);
            return;
        }
        GL32C.glDrawElementsBaseVertex(pipeline.mode, indexCount, indexType, (long) firstIndex * indexBytes, baseVertex);
    }

    @Override
    public void multiDrawIndexed(MultiDraw draws) {
        if (pipeline.desc.numbered()) {
            for (int i = 0; i < draws.size(); i++) {
                GL30C.glVertexAttribI1i(1, draws.baseVertex(i));
                GL11C.glDrawElements(pipeline.mode, draws.count(i), indexType, draws.offset(i));
            }
            return;
        }
        if (draws.size() > 0) {
            GL32C.nglMultiDrawElementsBaseVertex(pipeline.mode, draws.countsAddress(), indexType, draws.offsetsAddress(),
                    draws.size(), draws.baseVerticesAddress());
        }
    }

    @Override
    public void drawIndexedIndirect(GpuBuffer commands, long offset, int count, int stride) {
        GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, ((GlBuffer) commands).id);
        indirectBound = true;
        if (count == 1) {
            GL40C.glDrawElementsIndirect(pipeline.mode, indexType, offset);
        } else {
            GL43C.glMultiDrawElementsIndirect(pipeline.mode, indexType, offset, count, stride);
        }
    }

    @Override
    public void writeTimestamp(TimerPool pool, int index) {
        ((GlTimerPool) pool).write(index);
    }

    @Override
    public void beginQuery(OcclusionQuery query) {
        org.lwjgl.opengl.GL15C.glBeginQuery(org.lwjgl.opengl.GL15C.GL_SAMPLES_PASSED, ((GlOcclusionQuery) query).id);
    }

    @Override
    public void endQuery() {
        org.lwjgl.opengl.GL15C.glEndQuery(org.lwjgl.opengl.GL15C.GL_SAMPLES_PASSED);
    }

    @Override
    public void end() {
        if (!open) {
            return;
        }
        open = false;
        if (indirectBound) {
            GL15C.glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, 0);
        }
        pipeline = null;
        guest.restorePass();
    }
}
