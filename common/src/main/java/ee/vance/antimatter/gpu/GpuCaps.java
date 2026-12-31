package ee.vance.antimatter.gpu;

/**
 * What the current backend can do. Probed once on the render thread when the device is created; plain fields so hot
 * paths read them for free. Features pick their code path from these flags, never from vendor names.
 *
 * <p>Each flag says how it maps to renderpearl on 26.x.
 */
public final class GpuCaps {
    /** "OpenGL" here; "Vulkan" or "OpenGL" behind renderpearl on 26.x. */
    public final String backend;
    public final String vendor;
    public final String renderer;
    /** Driver version string. */
    public final String version;
    public final int apiMajor;
    public final int apiMinor;
    /** Dedicated video memory in KiB, -1 when unknown. */
    public final long vramKb;
    public final int maxTextureSize;
    public final int uniformOffsetAlignment;
    /** Largest texel buffer, in texels. */
    public final int maxTexelBufferElements;
    /** GL only: occlusion queries with conditional rendering (renderpearl: none). */
    public final boolean occlusionQueries;
    /** GL only: transform feedback (renderpearl: none). */
    public final boolean transformFeedback;

    /** GPU timestamp queries ({@link TimerPool}). GL 3.3 / ARB_timer_query; renderpearl: always. */
    public final boolean timestamps;
    /** Nanoseconds per timestamp tick: 1 on GL, DeviceInfo.timestampPeriod on renderpearl. */
    public final double timestampPeriodNs;
    /** {@link GpuDevice#gpuTimeNs()} reads the GPU clock from the CPU. GL: GL_TIMESTAMP; renderpearl: no API. */
    public final boolean timestampNow;
    /** A fence of the frame still being recorded may be waited on. GL: yes; renderpearl: no (submit first). */
    public final boolean midFrameWait;
    /** Buffers can stay mapped while the GPU uses them (GL 4.4 / ARB_buffer_storage). */
    public final boolean persistentMapping;
    /** glMultiDrawElementsBaseVertex with separate arrays. GL 3.2 core: always; renderpearl Vulkan: no. */
    public final boolean multiDrawSeparate;
    /** One indirect draw from a buffer (GL 4.0 / ARB_draw_indirect; renderpearl: always). */
    public final boolean drawIndirect;
    /** Many indirect draws in one call (GL 4.3 / ARB_multi_draw_indirect; renderpearl Vulkan: always). */
    public final boolean multiDrawIndirect;
    /** Non-zero first instance (GL 4.2 / ARB_base_instance). */
    public final boolean baseInstance;
    /** Compute dispatch (GL 4.3 / ARB_compute_shader). renderpearl 26.4 has no compute stage: false there. */
    public final boolean compute;
    /** Storage buffers in shaders (GL 4.3). renderpearl 26.4: none (texel buffers only). */
    public final boolean storageBuffers;
    /** Direct state access (GL only, informational). */
    public final boolean directStateAccess;
    /** GLSL 3.30 (else shaders are compiled as GLSL 1.50 after translation). */
    public final boolean glsl330;
    /** Clip space depth runs 0..1 (Vulkan, or GL with clip control). Vanilla 1.21.1 GL: false. */
    public final boolean depthZeroToOne;
    /**
     * The window's back buffer is a render target ({@link GpuDevice#windowTarget()}). GL default framebuffer only:
     * renderpearl's swapchain images are copy destinations, never attachments.
     */
    public final boolean windowTarget;

    public GpuCaps(String backend, String vendor, String renderer, String version, int apiMajor, int apiMinor, long vramKb,
                   int maxTextureSize, int uniformOffsetAlignment, int maxTexelBufferElements,
                   boolean occlusionQueries, boolean transformFeedback, boolean timestamps, double timestampPeriodNs,
                   boolean timestampNow, boolean midFrameWait, boolean persistentMapping, boolean multiDrawSeparate,
                   boolean drawIndirect, boolean multiDrawIndirect, boolean baseInstance, boolean compute,
                   boolean storageBuffers, boolean directStateAccess, boolean glsl330, boolean depthZeroToOne,
                   boolean windowTarget) {
        this.backend = backend;
        this.vendor = vendor;
        this.renderer = renderer;
        this.version = version;
        this.apiMajor = apiMajor;
        this.apiMinor = apiMinor;
        this.vramKb = vramKb;
        this.maxTextureSize = maxTextureSize;
        this.uniformOffsetAlignment = uniformOffsetAlignment;
        this.maxTexelBufferElements = maxTexelBufferElements;
        this.occlusionQueries = occlusionQueries;
        this.transformFeedback = transformFeedback;
        this.timestamps = timestamps;
        this.timestampPeriodNs = timestampPeriodNs;
        this.timestampNow = timestampNow;
        this.midFrameWait = midFrameWait;
        this.persistentMapping = persistentMapping;
        this.multiDrawSeparate = multiDrawSeparate;
        this.drawIndirect = drawIndirect;
        this.multiDrawIndirect = multiDrawIndirect;
        this.baseInstance = baseInstance;
        this.compute = compute;
        this.storageBuffers = storageBuffers;
        this.directStateAccess = directStateAccess;
        this.glsl330 = glsl330;
        this.depthZeroToOne = depthZeroToOne;
        this.windowTarget = windowTarget;
    }
}
