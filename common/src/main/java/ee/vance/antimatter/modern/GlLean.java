package ee.vance.antimatter.modern;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.backend.opengl.BufferStorage;
import com.mojang.renderpearl.backend.opengl.GlBuffer;
import com.mojang.renderpearl.backend.opengl.GlCommandEncoder;
import com.mojang.renderpearl.backend.opengl.GlConst;
import com.mojang.renderpearl.backend.opengl.GlProgram;
import com.mojang.renderpearl.backend.opengl.GlRenderPass;
import com.mojang.renderpearl.backend.opengl.GlSampler;
import com.mojang.renderpearl.backend.opengl.GlStateManager;
import com.mojang.renderpearl.backend.opengl.GlTexture;
import com.mojang.renderpearl.backend.opengl.GlTextureView;
import com.mojang.renderpearl.backend.opengl.Uniform;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import ee.vance.antimatter.core.Solo;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL33C;

/**
 * The game's OpenGL side tells the driver everything again for every pass and every pipeline: the same blocks of
 * settings, the same textures with the same two limits, the same samplers. Each of those calls costs time in the driver,
 * and changing a texture's limits makes it look at the texture again. Here only what differs from the last time is said.
 * Notes are kept by the game's buffer and sampler objects, not by OpenGL's numbers, because numbers are given again.
 */
public final class GlLean {
    private static final int BLOCKS = 40, UNITS = 32;
    private static final GlBuffer[] block = new GlBuffer[BLOCKS];
    private static final long[] blockAt = new long[BLOCKS], blockSize = new long[BLOCKS];
    private static final Object[] sampler = new Object[UNITS];
    private static final int[] list = new int[UNITS];
    /** The game told the driver things itself (switched off for a while): nothing noted here holds any more. */
    private static boolean stale;
    private static int age;

    private GlLean() {
    }

    private static void block(int binding, GpuBufferSlice s) {
        GlBuffer b = (GlBuffer) s.buffer();
        if (binding < BLOCKS) {
            if (block[binding] == b && blockAt[binding] == s.offset() && blockSize[binding] == s.length()) {
                return;
            }
            block[binding] = b;
            blockAt[binding] = s.offset();
            blockSize[binding] = s.length();
        }
        GL33C.glBindBufferRange(GL33C.GL_UNIFORM_BUFFER, binding, b.handle(), s.offset(), s.length());
    }

    private static void sampler(int unit, Object s, int id) {
        if (sampler[unit] == s && s != null) return;
        sampler[unit] = s;
        GL33C.glBindSampler(unit, id);
    }

    /** Something else than the game's draws used this unit. */
    static void forget(int unit) {
        sampler[unit] = null;
    }

    private static void texture(GlStateManager state, int unit, GlTextureView view) {
        GlTexture t = view.texture();
        int low = view.baseMipLevel(), high = low + view.mipLevels() - 1, limits = age << 16 | low << 8 | high;
        boolean cube = (t.usage() & 16) != 0;
        if (cube) {
            state._activeTexture(GL33C.GL_TEXTURE0 + unit);
            GL33C.glBindTexture(GL33C.GL_TEXTURE_CUBE_MAP, t.glId());
        } else if (state.TEXTURES[unit].binding != t.glId() || t.antimatter$limits != limits) {
            state._activeTexture(GL33C.GL_TEXTURE0 + unit);
            state._bindTexture(t.glId());
        } else {
            return;
        }
        if (t.antimatter$limits == limits) return;
        t.antimatter$limits = limits;
        int target = cube ? GL33C.GL_TEXTURE_CUBE_MAP : GL33C.GL_TEXTURE_2D;
        GL33C.glTexParameteri(target, GL33C.GL_TEXTURE_BASE_LEVEL, low);
        GL33C.glTexParameteri(target, GL33C.GL_TEXTURE_MAX_LEVEL, high);
    }

    /** A buffer read as a list of texels: every buffer has one texture for that, instead of one texture given to buffer after buffer. */
    private static void texels(GlStateManager state, Uniform.Utb u, GlBuffer b) {
        int unit = u.samplerIndex(), format = GlConst.toGlInternalId(u.format());
        if (b.antimatter$list != 0 && b.antimatter$listFormat == format) {
            if (list[unit] == b.antimatter$list) {
                return;
            }
            state._activeTexture(GL33C.GL_TEXTURE0 + unit);
            GL33C.glBindTexture(GL33C.GL_TEXTURE_BUFFER, list[unit] = b.antimatter$list);
        } else {
            if (b.antimatter$list == 0) b.antimatter$list = state._genTexture();
            b.antimatter$listFormat = format;
            state._activeTexture(GL33C.GL_TEXTURE0 + unit);
            GL33C.glBindTexture(GL33C.GL_TEXTURE_BUFFER, list[unit] = b.antimatter$list);
            GL33C.glTexBuffer(GL33C.GL_TEXTURE_BUFFER, format, b.handle());
        }
    }

    /** A buffer goes away, and its texture with it. */
    public static void closed(GlStateManager state, GlBuffer b) {
        int t = b.antimatter$list;
        if (t == 0) return;
        b.antimatter$list = 0;
        for (int i = 0; i < UNITS; i++) if (list[i] == t) list[i] = 0;
        state._deleteTexture(t);
    }

    /** The game does it itself. */
    public static void off() {
        stale = true;
    }

    /** A pass begins. Next to other mods, which may have used OpenGL on their own since the last one, the notes start anew; so do the game's. */
    static void pass() {
        if (Solo.alone()) return;
        program = -1;
        polygons = 0;
        notes();
    }

    private static void fresh() {
        stale = false;
        age = age + 1 & 0x7FFF;
        notes();
    }

    private static void notes() {
        java.util.Arrays.fill(block, null);
        java.util.Arrays.fill(sampler, null);
        java.util.Arrays.fill(list, 0);
    }

    /** Everything a draw needs, as the game's setupDraw. */
    public static void setup(GlCommandEncoder e, GlRenderPass p) {
        if (stale) fresh();
        GlStateManager state = e.stateManager;
        if (p.vertexBufferDirty) {
            p.pipeline.vertexArray().bind(p.vertexBuffers);
            p.vertexBufferDirty = false;
        }
        if (p.indexBufferDirty) {
            p.indexBufferDirty = false;
            GL33C.glBindBuffer(GL33C.GL_ELEMENT_ARRAY_BUFFER, ((GlBuffer) p.indexBuffer).handle());
        }
        if (e.lastPipeline != p.pipeline) {
            p.pipeline.bind();
            e.lastPipeline = p.pipeline;
        }
        GlProgram program = p.pipeline.program();
        if (p.pushConstantsDirty) {
            p.pushConstantsDirty = false;
            if (program.pushConstant() != null) block(program.pushConstant().blockBinding(), p.pushConstants);
        }
        if (p.anyUniformDirty) {
            p.anyUniformDirty = false;
            for (int i = 0, n = p.dirtyUniforms.size(); i < n; i++) {
                if (!p.dirtyUniforms.getBoolean(i)) continue;
                p.dirtyUniforms.set(i, false);
                Uniform u = program.getUniform(i);
                if (u == null) continue;
                Object v = p.uniforms.get(i);
                if (u instanceof Uniform.Ubo b) {
                    block(b.blockBinding(), (GpuBufferSlice) v);
                } else if (u instanceof Uniform.Sampler s) {
                    if (v == null) continue;
                    TextureViewAndSampler t = (TextureViewAndSampler) v;
                    texture(state, s.samplerIndex(), (GlTextureView) t.view());
                    sampler(s.samplerIndex(), t.sampler(), ((GlSampler) t.sampler()).getId());
                } else if (u instanceof Uniform.Utb b) {
                    texels(state, b, (GlBuffer) ((GpuBufferSlice) v).buffer());
                } else if (u instanceof Uniform.InputAttachment a) {
                    if (v == null) continue;
                    texture(state, a.samplerIndex(), (GlTextureView) v);
                    sampler(a.samplerIndex(), null, 0);
                }
            }
        }
        if (p.scissorStateDirty) {
            p.scissorStateDirty = false;
            if (p.isScissorEnabled()) {
                state._enableScissorTest();
                GL33C.glScissor(p.getScissorX(), p.getScissorY(), p.getScissorWidth(), p.getScissorHeight());
            } else {
                state._disableScissorTest();
            }
        }
    }

    // ---- vertex buffers: kept with the vertex array they are bound in

    /** What a vertex array has bound: a buffer and a place per slot. */
    public static final class Bound {
        final GlBuffer[] buffer = new GlBuffer[CompiledRenderPipeline.CreateInfo.MAX_VERTEX_BUFFERS];
        final long[] at = new long[CompiledRenderPipeline.CreateInfo.MAX_VERTEX_BUFFERS];

        /** True: the slot has it already. */
        public boolean has(int slot, GpuBufferSlice s) {
            GlBuffer b = (GlBuffer) s.buffer();
            if (buffer[slot] == b && at[slot] == s.offset()) return true;
            buffer[slot] = b;
            at[slot] = s.offset();
            return false;
        }
    }

    /** Whether buffers can stay mapped. */
    public static boolean lasting() {
        return GL.getCapabilities().GL_ARB_buffer_storage;
    }

    public static BufferStorage immutable() {
        return new BufferStorage.Immutable();
    }

    private static int polygons;

    /** True: polygons are drawn this way already. */
    public static boolean polygons(int mode) {
        if (polygons == mode) return true;
        polygons = mode;
        return false;
    }

    private static int program = -1;

    /** True: this program is in use already. -1: another one than the game knows of. */
    public static boolean program(int id) {
        if (program == id && id > 0) return true;
        program = id;
        return false;
    }

    /** Names for debuggers: only when somebody asks. */
    public static boolean unnamed() {
        return !GpuPasses.on;
    }
}
