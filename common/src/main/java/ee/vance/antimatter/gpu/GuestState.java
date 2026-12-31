package ee.vance.antimatter.gpu;

/**
 * Implicit state Antimatter shares with vanilla 1.21.1's GL renderer. Only GL-only features (direct present) touch
 * it. Nothing like it exists on renderpearl: there every pass names its attachments and no binding survives a pass.
 */
public interface GuestState {
    /** Binds a target for vanilla's following draws and reads (GL_FRAMEBUFFER), as if vanilla had bound it. */
    void bind(RenderTarget target);

    /** Where vanilla has the window bound (draw, read or both), binds this target instead. */
    void replaceWindowBinding(RenderTarget target);

    /** True when the window is bound for drawing right now. */
    boolean windowBoundForDraw();

    /** The full target is current for drawing, without a clipped viewport, scissor or unknown external binding. */
    default boolean drawsWhole(RenderTarget target) {
        return false;
    }

    /** Current 2D binding on the active texture unit, for a batch of vanilla texture uploads. */
    int boundTexture2D();

    /** Bind through vanilla's texture cache on the active unit. */
    void bindTexture2D(int texture);

    /**
     * A 2D color texture that vanilla or another mod owns (by its GL name), to sample in a pass. Closing it leaves the
     * texture alone; every pass that samples it sets its filtering and wrapping again, since the owner may change them.
     */
    GpuTexture borrowTexture2D(int name, GpuFormat format, int width, int height);

    /** The other way round: the OpenGL name of a texture of ours, for code that draws with OpenGL itself. */
    int nameOf(GpuTexture texture);

    /** Whether sRGB conversion on writes is on (GL_FRAMEBUFFER_SRGB). Queried: GL keeps no cache of it. */
    boolean srgbWrites();

    /**
     * Binds a buffer as vanilla's vertex source (GL_ARRAY_BUFFER) for the vertex attribute setup that follows, through
     * vanilla's own binder. For guest draws that go through vanilla's shaders (the render core's submission path).
     * On renderpearl vertex buffers are set on a render pass instead.
     */
    void bindArrayBuffer(GpuBuffer buffer);

    /** Binds a buffer as the index buffer of the bound vertex array (GL_ELEMENT_ARRAY_BUFFER), through vanilla's binder. */
    void bindElementBuffer(GpuBuffer buffer);
}
