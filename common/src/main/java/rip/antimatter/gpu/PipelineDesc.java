package rip.antimatter.gpu;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything a pipeline is, spelled out: shaders, vertex layout, uniform slots, and every piece of fixed-function
 * state. Nothing is inherited from whatever ran before (renderpearl's {@code CompiledRenderPipeline.CreateInfo} works
 * the same way). Built once, at setup; never per frame.
 *
 * <p>Shaders are portable GLSL files {@code assets/antimatter/shaders/gpu/<name>.vsh} and {@code .fsh} in the mod jar
 *. Bindings are not written in the shader: the uniform names declared here, in order, are the
 * slots a pass binds, on every backend.
 */
public final class PipelineDesc {
    public final String name;
    public final String vertexShader;
    public final String fragmentShader;
    int stride;
    final List<Attrib> attribs = new ArrayList<>();
    final List<Uniform> uniforms = new ArrayList<>();
    Topology topology = Topology.TRIANGLES;
    Blend blend;
    CompareOp depthTest;
    boolean depthWrite;
    boolean cull;
    int colorMask = COLOR_ALL;
    float offsetFactor;
    float offsetUnits;
    boolean numbered;

    public static final int COLOR_R = 1;
    public static final int COLOR_G = 2;
    public static final int COLOR_B = 4;
    public static final int COLOR_A = 8;
    public static final int COLOR_ALL = 15;

    private PipelineDesc(String name, String vertexShader, String fragmentShader) {
        this.name = name;
        this.vertexShader = vertexShader;
        this.fragmentShader = fragmentShader;
    }

    /** Pipeline {@code name} with shaders {@code <shader>.vsh} and {@code <shader>.fsh}. */
    public static PipelineDesc of(String name, String shader) {
        return new PipelineDesc(name, shader, shader);
    }

    public static PipelineDesc of(String name, String vertexShader, String fragmentShader) {
        return new PipelineDesc(name, vertexShader, fragmentShader);
    }

    /** Bytes per vertex of the single vertex buffer. */
    public PipelineDesc stride(int bytes) {
        this.stride = bytes;
        return this;
    }

    /** Vertex input {@code name} at {@code layout(location = location)}, {@code offset} bytes into the vertex. */
    public PipelineDesc attrib(int location, String name, VertexFormat format, int offset) {
        attribs.add(new Attrib(location, name, format, offset));
        return this;
    }

    /**
     * For a shader that has no vertex inputs and goes by gl_VertexIndex alone: its numbers come from a buffer, and every draw is one of its own. Some old
     * drivers do not number the corners of a list of draws as they should (gpu/gl/CornerTest).
     */
    public PipelineDesc numbered(boolean on) {
        if (on && !attribs.isEmpty()) throw new IllegalStateException("has vertex inputs of its own");
        numbered = on;
        return this;
    }

    public boolean numbered() {
        return numbered;
    }

    /** A std140 uniform block, by block name. Its slot is its position among this pipeline's uniforms. */
    public PipelineDesc uniformBuffer(String name) {
        uniforms.add(new Uniform(name, UniformKind.UNIFORM_BUFFER));
        return this;
    }

    /**
     * A buffer read as a texel array ({@code samplerBuffer} / {@code usamplerBuffer}), by name. Its slot is its position
     * among this pipeline's uniforms. renderpearl: {@code UniformType.TEXEL_BUFFER}.
     */
    public PipelineDesc texelBuffer(String name) {
        uniforms.add(new Uniform(name, UniformKind.TEXEL_BUFFER));
        return this;
    }

    /** A sampler uniform, by name. Its slot is its position among this pipeline's uniforms. */
    public PipelineDesc sampler(String name) {
        uniforms.add(new Uniform(name, UniformKind.SAMPLER));
        return this;
    }

    /** Blending on (null: off). */
    public PipelineDesc blend(Blend b) {
        this.blend = b;
        return this;
    }

    /** Depth test with this comparison (null: no depth test, and then no depth writes either). */
    public PipelineDesc depth(CompareOp test, boolean write) {
        this.depthTest = test;
        this.depthWrite = write;
        return this;
    }

    public PipelineDesc cull(boolean on) {
        this.cull = on;
        return this;
    }

    public PipelineDesc colorMask(int mask) {
        this.colorMask = mask;
        return this;
    }

    public int stride() {
        return stride;
    }

    public List<Attrib> attribs() {
        return attribs;
    }

    public List<Uniform> uniforms() {
        return uniforms;
    }

    public Topology topology() {
        return topology;
    }

    public Blend blend() {
        return blend;
    }

    public CompareOp depthTest() {
        return depthTest;
    }

    public boolean depthWrite() {
        return depthWrite;
    }

    public boolean cull() {
        return cull;
    }

    public int colorMask() {
        return colorMask;
    }

    public boolean offset() {
        return false;
    }

    public float offsetFactor() {
        return offsetFactor;
    }

    public float offsetUnits() {
        return offsetUnits;
    }

    public record Attrib(int location, String name, VertexFormat format, int offset) {
    }

    public record Uniform(String name, UniformKind kind) {
        /** Takes a texture unit (samplers and texel buffers) rather than a uniform block binding. */
        public boolean textureUnit() {
            return kind != UniformKind.UNIFORM_BUFFER;
        }
    }

    public enum UniformKind {
        UNIFORM_BUFFER, SAMPLER, TEXEL_BUFFER
    }

    /** Texel formats of a texel buffer (renderpearl {@code GpuFormat} names). */
    public enum TexelFormat {
        /** RGBA32_FLOAT. */
        RGBA32F(16),
        /** RG32_UINT. */
        RG32UI(8),
        /** R32_UINT. */
        R32UI(4),
        /** RGBA8_UNORM. */
        RGBA8(4);

        public final int bytes;

        TexelFormat(int bytes) {
            this.bytes = bytes;
        }
    }

    /** Color and alpha factors and operations, renderpearl {@code BlendFunction}. */
    public record Blend(Factor srcColor, Factor dstColor, Op colorOp, Factor srcAlpha, Factor dstAlpha, Op alphaOp) {
        public static final Blend TRANSLUCENT = new Blend(Factor.SRC_ALPHA, Factor.ONE_MINUS_SRC_ALPHA, Op.ADD,
                Factor.ONE, Factor.ONE_MINUS_SRC_ALPHA, Op.ADD);
        public static final Blend ADDITIVE = new Blend(Factor.ONE, Factor.ONE, Op.ADD, Factor.ONE, Factor.ONE, Op.ADD);
    }

    public enum Factor {
        ZERO, ONE, SRC_COLOR, ONE_MINUS_SRC_COLOR, DST_COLOR, ONE_MINUS_DST_COLOR, SRC_ALPHA, ONE_MINUS_SRC_ALPHA,
        DST_ALPHA, ONE_MINUS_DST_ALPHA
    }

    public enum Op {
        ADD, SUBTRACT, REVERSE_SUBTRACT, MIN, MAX
    }

    public enum CompareOp {
        ALWAYS, NEVER, LESS, LESS_EQUAL, EQUAL, NOT_EQUAL, GREATER, GREATER_EQUAL
    }

    public enum Topology {
        POINTS, LINES, LINE_STRIP, TRIANGLES, TRIANGLE_STRIP, TRIANGLE_FAN
    }

    /** Vertex attribute formats (renderpearl {@code GpuFormat} names in the comments). */
    public enum VertexFormat {
        /** R32_FLOAT. */
        FLOAT1(1, false, false),
        /** RG32_FLOAT. */
        FLOAT2(2, false, false),
        /** RGB32_FLOAT. */
        FLOAT3(3, false, false),
        /** RGBA32_FLOAT. */
        FLOAT4(4, false, false),
        /** RGBA8_UNORM. */
        UBYTE4_NORM(4, true, false),
        /** RG16_SINT read as ivec2. */
        SHORT2_INT(2, false, true),
        /** RGB8_SNORM (3 signed bytes, normalized). */
        BYTE3_NORM(3, true, false),
        /** R8_UINT read as uint. */
        UBYTE1_INT(1, false, true),
        /** RG8_UINT read as uvec2. */
        UBYTE2_INT(2, false, true),
        /** R32_UINT read as uint. */
        UINT1(1, false, true);

        public final int components;
        public final boolean normalized;
        public final boolean integer;

        VertexFormat(int components, boolean normalized, boolean integer) {
            this.components = components;
            this.normalized = normalized;
            this.integer = integer;
        }
    }
}
