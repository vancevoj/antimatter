package ee.vance.antimatter.gpu.gl;

import ee.vance.antimatter.gpu.OcclusionQuery;
import ee.vance.antimatter.gpu.CommandEncoder;
import ee.vance.antimatter.gpu.ComputePipeline;
import ee.vance.antimatter.gpu.GpuBuffer;
import ee.vance.antimatter.gpu.GpuCaps;
import ee.vance.antimatter.gpu.GpuDevice;
import ee.vance.antimatter.gpu.GpuException;
import ee.vance.antimatter.gpu.GpuFence;
import ee.vance.antimatter.gpu.GpuFormat;
import ee.vance.antimatter.gpu.GpuTexture;
import ee.vance.antimatter.gpu.GuestState;
import ee.vance.antimatter.gpu.Pipeline;
import ee.vance.antimatter.gpu.PipelineDesc;
import ee.vance.antimatter.gpu.RenderTarget;
import ee.vance.antimatter.gpu.TargetFormat;
import ee.vance.antimatter.gpu.TimerPool;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GLCapabilities;

import java.nio.ByteBuffer;

/**
 * The OpenGL backend for 1.21.1: a guest in vanilla's GL context (see {@link GlGuest} for the state contract).
 * Everything executes immediately; resources are plain GL objects.
 */
public final class GlDevice implements GpuDevice {
    private final GpuCaps caps;
    private final GlGuest guest = new GlGuest();
    private final GlEncoder encoder = new GlEncoder(guest);
    private final GlTarget window = GlTarget.window();

    private GlDevice(GpuCaps caps) {
        this.caps = caps;
    }

    public static GlDevice create() {
        return new GlDevice(probe());
    }

    private static String str(String s) {
        return s == null ? "?" : s;
    }

    private static GpuCaps probe() {
        GLCapabilities c = GL.getCapabilities();
        String vendor = str(GL11C.glGetString(GL11C.GL_VENDOR));
        String renderer = str(GL11C.glGetString(GL11C.GL_RENDERER));
        String version = str(GL11C.glGetString(GL11C.GL_VERSION));
        int major = c.OpenGL46 ? 4 : c.OpenGL40 ? 4 : 3;
        int minor = c.OpenGL46 ? 6 : c.OpenGL45 ? 5 : c.OpenGL44 ? 4 : c.OpenGL43 ? 3 : c.OpenGL42 ? 2
                : c.OpenGL41 ? 1 : c.OpenGL40 ? 0 : c.OpenGL33 ? 3 : c.OpenGL32 ? 2 : 0;
        long vram = -1;
        if (c.GL_NVX_gpu_memory_info) {
            vram = GL11C.glGetInteger(0x9047); // GPU_MEMORY_INFO_DEDICATED_VIDMEM_NVX
        } else if (c.GL_ATI_meminfo) {
            int[] v = new int[4];
            GL11C.glGetIntegerv(0x87FC, v); // TEXTURE_FREE_MEMORY_ATI: free memory, not the card's size
            vram = ee.vance.antimatter.early.HardwareDefaults.cardSizeKb(v[0]);
        }
        int maxTex = GL11C.glGetInteger(GL11C.GL_MAX_TEXTURE_SIZE);
        int uboAlign = GL11C.glGetInteger(GL31C.GL_UNIFORM_BUFFER_OFFSET_ALIGNMENT);
        int texels = GL11C.glGetInteger(GL31C.GL_MAX_TEXTURE_BUFFER_SIZE);
        GL11C.glGetError();
        boolean timer = c.OpenGL33 || c.GL_ARB_timer_query;
        return new GpuCaps("OpenGL", vendor, renderer, version, major, minor, vram, maxTex, uboAlign, texels,
                c.OpenGL33 || c.GL_ARB_occlusion_query2, true,
                timer, 1.0, timer, true,
                c.OpenGL44 || c.GL_ARB_buffer_storage,
                c.OpenGL32 || c.GL_ARB_draw_elements_base_vertex,
                c.OpenGL40 || c.GL_ARB_draw_indirect,
                c.OpenGL43 || c.GL_ARB_multi_draw_indirect,
                c.OpenGL42 || c.GL_ARB_base_instance,
                c.OpenGL43 || c.GL_ARB_compute_shader,
                c.OpenGL43 || c.GL_ARB_shader_storage_buffer_object,
                c.OpenGL45 || c.GL_ARB_direct_state_access,
                c.OpenGL33,
                false,
                true);
    }

    @Override
    public GpuCaps caps() {
        return caps;
    }

    @Override
    public CommandEncoder encoder() {
        return encoder;
    }

    @Override
    public GpuBuffer createBuffer(String label, int usage, long size) {
        return GlBuffer.create(usage, size, null, caps.persistentMapping);
    }

    @Override
    public GpuBuffer createBuffer(String label, int usage, ByteBuffer data) {
        return GlBuffer.create(usage, data.remaining(), data, caps.persistentMapping);
    }

    @Override
    public GpuTexture createTexture(String label, int usage, GpuFormat format, int width, int height) {
        return GlTexture.create(format, width, height);
    }

    @Override
    public RenderTarget createTarget(String label, GpuTexture color, GpuTexture depth) {
        return GlTarget.owned(guest, (GlTexture) color, (GlTexture) depth);
    }

    @Override
    public RenderTarget windowTarget() {
        return window;
    }

    @Override
    public RenderTarget vanillaTarget(Object vanillaRenderTarget) {
        return GlTarget.vanilla((com.mojang.blaze3d.pipeline.RenderTarget) vanillaRenderTarget);
    }

    @Override
    public TargetFormat describe(RenderTarget target) {
        GlTarget t = (GlTarget) target;
        int fb = t.fbo();
        boolean win = fb == 0;
        guest.syncFramebuffers();
        guest.tempRead(fb);
        int rd = GL30C.GL_READ_FRAMEBUFFER;
        int color = win ? GL11C.GL_BACK_LEFT : GL30C.GL_COLOR_ATTACHMENT0;
        int depth = win ? GL11C.GL_DEPTH : GL30C.GL_DEPTH_ATTACHMENT;
        int stencil = win ? GL11C.GL_STENCIL : GL30C.GL_STENCIL_ATTACHMENT;
        int[] r = new int[9];
        if (param(rd, color, GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11C.GL_NONE) {
            r[0] = param(rd, color, GL30C.GL_FRAMEBUFFER_ATTACHMENT_RED_SIZE);
            r[1] = param(rd, color, GL30C.GL_FRAMEBUFFER_ATTACHMENT_GREEN_SIZE);
            r[2] = param(rd, color, GL30C.GL_FRAMEBUFFER_ATTACHMENT_BLUE_SIZE);
            r[3] = param(rd, color, GL30C.GL_FRAMEBUFFER_ATTACHMENT_ALPHA_SIZE);
            r[4] = param(rd, color, GL30C.GL_FRAMEBUFFER_ATTACHMENT_COMPONENT_TYPE);
            r[5] = param(rd, color, GL30C.GL_FRAMEBUFFER_ATTACHMENT_COLOR_ENCODING);
        }
        if (param(rd, depth, GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11C.GL_NONE) {
            r[6] = param(rd, depth, GL30C.GL_FRAMEBUFFER_ATTACHMENT_DEPTH_SIZE);
            r[7] = param(rd, depth, GL30C.GL_FRAMEBUFFER_ATTACHMENT_COMPONENT_TYPE);
        }
        if (param(rd, stencil, GL30C.GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) != GL11C.GL_NONE) {
            r[8] = param(rd, stencil, GL30C.GL_FRAMEBUFFER_ATTACHMENT_STENCIL_SIZE);
        }
        // GL_SAMPLE_BUFFERS describes the draw framebuffer.
        guest.tempDraw(fb);
        int samples = GL11C.glGetInteger(GL30C.GL_SAMPLE_BUFFERS);
        guest.restoreFramebuffers();
        return new TargetFormat(r[0], r[1], r[2], r[3], r[4], r[5], r[6], r[7], r[8], samples);
    }

    private static int param(int fb, int attachment, int pname) {
        return GL30C.glGetFramebufferAttachmentParameteri(fb, attachment, pname);
    }

    @Override
    public Pipeline createPipeline(PipelineDesc desc) {
        return new GlPipeline(desc, caps.glsl330);
    }

    @Override
    public ComputePipeline createCompute(String shader, String... uniforms) {
        if (!caps.compute) {
            throw new GpuException("compute is not supported here");
        }
        return new GlCompute(shader, uniforms);
    }

    @Override
    public GpuFence createFence() {
        return new GlFence();
    }

    @Override
    public TimerPool createTimerPool(int size) {
        if (!caps.timestamps) {
            throw new GpuException("timestamp queries are not supported here");
        }
        return new GlTimerPool(size);
    }

    @Override
    public OcclusionQuery createOcclusionQuery() {
        if (!caps.occlusionQueries) {
            throw new GpuException("occlusion queries are not supported here");
        }
        return new GlOcclusionQuery();
    }

    @Override
    public boolean invertedConditional() {
        var c = org.lwjgl.opengl.GL.getCapabilities();
        return c.OpenGL45 || c.GL_ARB_conditional_render_inverted;
    }

    @Override
    public long gpuTimeNs() {
        return GL33C.glGetInteger64(GL33C.GL_TIMESTAMP);
    }

    @Override
    public int pollError() {
        int first = GL11C.glGetError();
        if (first != GL11C.GL_NO_ERROR) {
            for (int i = 0; i < 16 && GL11C.glGetError() != GL11C.GL_NO_ERROR; i++) {
                // drain
            }
        }
        return first;
    }

    @Override
    public GuestState guest() {
        return guest;
    }
}
