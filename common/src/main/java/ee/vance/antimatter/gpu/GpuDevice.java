package ee.vance.antimatter.gpu;

import java.nio.ByteBuffer;

/**
 * The GPU, shaped like a subset of renderpearl's {@code GpuDevice} (26.x). Creates resources; work is recorded through
 * {@link #encoder()}. All methods: render thread only. Creation may allocate; per-frame calls on the encoder, passes,
 * fences and timers do not.
 */
public interface GpuDevice {
    GpuCaps caps();

    /** The one command encoder (renderpearl also hands out a single encoder per device). */
    CommandEncoder encoder();

    /** {@code usage}: {@link GpuBuffer} USAGE_* flags. */
    GpuBuffer createBuffer(String label, int usage, long size);

    GpuBuffer createBuffer(String label, int usage, ByteBuffer data);

    /** {@code usage}: {@link GpuTexture} USAGE_* flags. */
    GpuTexture createTexture(String label, int usage, GpuFormat format, int width, int height);

    /** A render target over a color texture and an optional depth (or depth-stencil) texture of the same size. */
    RenderTarget createTarget(String label, GpuTexture color, GpuTexture depth);

    /**
     * The window's back buffer as a render target. Only when {@link GpuCaps#windowTarget} (GL default framebuffer);
     * throws otherwise. Nothing on renderpearl matches it: swapchain images are only copy destinations there.
     */
    RenderTarget windowTarget();

    /**
     * A vanilla render target ({@code com.mojang.blaze3d.pipeline.RenderTarget}) seen through this layer. Its current
     * framebuffer and size are read at each use, so resizes are followed. On 26.x vanilla targets carry renderpearl
     * textures, which map the same way.
     */
    RenderTarget vanillaTarget(Object vanillaRenderTarget);

    /** Formats and bit depths of a target's attachments (GL: queried; renderpearl: known from the texture format). */
    TargetFormat describe(RenderTarget target);

    /** Compiles a pipeline from portable shaders. Throws {@link GpuException} when it fails. */
    Pipeline createPipeline(PipelineDesc desc);

    /** Only when {@link GpuCaps#compute}. */
    ComputePipeline createCompute(String shader, String... uniforms);

    /** A reusable fence: armed by {@link CommandEncoder#signal}, checked without allocation. */
    GpuFence createFence();

    /** {@code size} timestamp slots. Only when {@link GpuCaps#timestamps}. */
    TimerPool createTimerPool(int size);

    /** An occlusion query (GL only, {@link GpuCaps#occlusionQueries}). */
    OcclusionQuery createOcclusionQuery();

    /**
     * {@link CommandEncoder#beginConditional} with {@code inverted} (GL 4.5 or ARB_conditional_render_inverted).
     * renderpearl: no conditional rendering at all.
     */
    default boolean invertedConditional() {
        return false;
    }

    /** The GPU clock in ns, read from the CPU. Only when {@link GpuCaps#timestampNow}. */
    long gpuTimeNs();

    /**
     * Returns and clears the backend's error state (0 = none). GL: glGetError drained; renderpearl: failures throw,
     * so this is always 0 there. For runtime proofs that a call is legal on this driver.
     */
    int pollError();

    /**
     * State Antimatter shares with vanilla 1.21.1's GL context, or null on a backend without shared implicit state
     * (renderpearl). Only GL-only features (direct present) use it.
     */
    GuestState guest();
}
