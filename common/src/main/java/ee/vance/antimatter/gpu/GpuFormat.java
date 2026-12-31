package ee.vance.antimatter.gpu;

/** Texture formats Antimatter uses, with their renderpearl names (26.x {@code GpuFormat}). */
public enum GpuFormat {
    /** RGBA8_UNORM. */
    RGBA8(true, false, false, 4),
    /** R8_UNORM. */
    R8(true, false, false, 1),
    /** R32_FLOAT. */
    R32F(true, false, false, 4),
    /** RGBA16_FLOAT. */
    RGBA16F(true, false, false, 8),
    /**
     * Depth exactly as vanilla 1.21.1 allocates its targets (unsized GL_DEPTH_COMPONENT from float data, the driver
     * picks the bits). renderpearl: D32_FLOAT, what 26.x vanilla targets use.
     */
    DEPTH_VANILLA(false, true, false, 4),
    /** D32_FLOAT. */
    DEPTH32F(false, true, false, 4),
    /** D32_FLOAT_S8_UINT (NeoForge's stencil-enabled main target). */
    DEPTH32F_STENCIL8(false, true, true, 8);

    public final boolean color;
    public final boolean depth;
    public final boolean stencil;
    public final int bytesPerPixel;

    GpuFormat(boolean color, boolean depth, boolean stencil, int bytesPerPixel) {
        this.color = color;
        this.depth = depth;
        this.stencil = stencil;
        this.bytesPerPixel = bytesPerPixel;
    }
}
