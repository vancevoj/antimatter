package rip.antimatter.gpu.gl;

import com.mojang.blaze3d.platform.GlStateManager;
import rip.antimatter.gpu.GpuException;
import rip.antimatter.gpu.Pipeline;
import rip.antimatter.gpu.PipelineDesc;
import rip.antimatter.gpu.PortableGlsl;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A pipeline on GL: one linked program, one vertex array (its layout), uniform slots resolved to texture units and
 * uniform block binding points at link time, and the fixed-function state as GL enums, so binding it is a handful of
 * cached setter calls.
 */
final class GlPipeline implements Pipeline {
    static final String ROOT = "/assets/antimatter/shaders/gpu/";

    final PipelineDesc desc;
    final int program;
    final int vao;
    final int mode;
    /** Per slot: texture unit for samplers, binding point for uniform blocks. */
    final int[] slotUnit;
    final boolean[] slotSampler;
    // State as GL values.
    final boolean blend;
    final int srcRgb;
    final int dstRgb;
    final int srcAlpha;
    final int dstAlpha;
    final int eqRgb;
    final int eqAlpha;
    final boolean depthTest;
    final int depthFunc;
    final boolean depthWrite;
    final boolean cull;
    final boolean red;
    final boolean green;
    final boolean blue;
    final boolean alpha;
    final boolean offset;
    // Vertex array state of this pipeline's VAO.
    // Compared by object, not GL id: a deleted buffer's id can be reused while the VAO still points at the old one.
    GlBuffer boundVertexBuffer;
    long boundVertexOffset = -1;
    GlBuffer boundIndexBuffer;
    boolean attribsEnabled;

    /** Pipelines with the same shaders, vertex inputs and uniforms share one program (linked once). */
    private static final Map<String, Shared> PROGRAMS = new HashMap<>();
    private final Shared shared;

    private static final class Shared {
        final String key;
        final int program;
        int refs;

        Shared(String key, int program) {
            this.key = key;
            this.program = program;
        }
    }

    GlPipeline(PipelineDesc d, boolean glsl330) {
        this.desc = d;
        int n = d.uniforms().size();
        slotUnit = new int[n];
        slotSampler = new boolean[n];
        int units = 0;
        int blocks = 0;
        for (int i = 0; i < n; i++) {
            slotSampler[i] = d.uniforms().get(i).textureUnit();
            slotUnit[i] = slotSampler[i] ? units++ : blocks++;
        }
        String key = d.vertexShader + "|" + d.fragmentShader + "|" + d.uniforms() + (d.numbered() ? "|numbered" : "");
        Shared s = PROGRAMS.get(key);
        if (s == null) {
            s = new Shared(key, link(d, glsl330));
            GlStateManager._glUseProgram(s.program);
            for (int i = 0; i < n; i++) {
                PipelineDesc.Uniform u = d.uniforms().get(i);
                if (u.textureUnit()) {
                    int loc = GL20C.glGetUniformLocation(s.program, u.name());
                    if (loc >= 0) {
                        GL20C.glUniform1i(loc, slotUnit[i]);
                    }
                } else {
                    int idx = GL31C.glGetUniformBlockIndex(s.program, u.name());
                    if (idx != GL31C.GL_INVALID_INDEX) {
                        GL31C.glUniformBlockBinding(s.program, idx, slotUnit[i]);
                    }
                }
            }
            GlGuest.restoreProgram();
            PROGRAMS.put(key, s);
        }
        s.refs++;
        this.shared = s;
        this.program = s.program;
        this.vao = GL30C.glGenVertexArrays();
        this.mode = mode(d.topology());
        PipelineDesc.Blend b = d.blend();
        blend = b != null;
        srcRgb = b == null ? GL11C.GL_ONE : factor(b.srcColor());
        dstRgb = b == null ? GL11C.GL_ZERO : factor(b.dstColor());
        srcAlpha = b == null ? GL11C.GL_ONE : factor(b.srcAlpha());
        dstAlpha = b == null ? GL11C.GL_ZERO : factor(b.dstAlpha());
        eqRgb = b == null ? GL14C.GL_FUNC_ADD : op(b.colorOp());
        eqAlpha = b == null ? GL14C.GL_FUNC_ADD : op(b.alphaOp());
        depthTest = d.depthTest() != null;
        depthFunc = depthTest ? compare(d.depthTest()) : GL11C.GL_ALWAYS;
        depthWrite = d.depthWrite();
        cull = d.cull();
        red = (d.colorMask() & PipelineDesc.COLOR_R) != 0;
        green = (d.colorMask() & PipelineDesc.COLOR_G) != 0;
        blue = (d.colorMask() & PipelineDesc.COLOR_B) != 0;
        alpha = (d.colorMask() & PipelineDesc.COLOR_A) != 0;
        offset = d.offset();
    }

    static String source(String name, PortableGlsl.Stage stage) {
        String path = ROOT + name + stage.extension;
        try (InputStream in = GlPipeline.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new GpuException("shader not found: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new GpuException("shader unreadable: " + path + ": " + e);
        }
    }

    /** The same shader with its corner numbers from a buffer, and the first number of the draw beside it. */
    static String numbered(String vertex) {
        int line = vertex.indexOf('\n') + 1; // the first one says the version
        return vertex.substring(0, line) + "in uint am_number;\nin int am_first;\n" + vertex.substring(line).replaceAll("\\bgl_VertexID\\b", "(am_first + int(am_number))");
    }

    private static int numbers;

    /** The vertex array of a numbered pipeline, bound by the caller: 0, 1, 2 and on, as many as an index of two bytes can name. */
    void number() {
        if (numbers == 0) {
            java.nio.ByteBuffer b = org.lwjgl.system.MemoryUtil.memAlloc(65536 * 4);
            for (int i = 0; i < 65536; i++) b.putInt(i * 4, i);
            numbers = org.lwjgl.opengl.GL15C.glGenBuffers();
            GlStateManager._glBindBuffer(org.lwjgl.opengl.GL15C.GL_ARRAY_BUFFER, numbers);
            org.lwjgl.opengl.GL15C.glBufferData(org.lwjgl.opengl.GL15C.GL_ARRAY_BUFFER, b, org.lwjgl.opengl.GL15C.GL_STATIC_DRAW);
            org.lwjgl.system.MemoryUtil.memFree(b);
        } else GlStateManager._glBindBuffer(org.lwjgl.opengl.GL15C.GL_ARRAY_BUFFER, numbers);
        GL30C.glVertexAttribIPointer(0, 1, GL11C.GL_UNSIGNED_INT, 4, 0L);
        GL20C.glEnableVertexAttribArray(0);
        attribsEnabled = true;
    }

    private static int link(PipelineDesc d, boolean glsl330) {
        List<PortableGlsl.Io> vsIo = new ArrayList<>();
        List<PortableGlsl.Io> fsIo = new ArrayList<>();
        String vs = PortableGlsl.toGl(source(d.vertexShader, PortableGlsl.Stage.VERTEX), PortableGlsl.Stage.VERTEX, glsl330, vsIo);
        String fs = PortableGlsl.toGl(source(d.fragmentShader, PortableGlsl.Stage.FRAGMENT), PortableGlsl.Stage.FRAGMENT, glsl330, fsIo);
        if (d.numbered()) vs = numbered(vs);
        int v = compile(GL20C.GL_VERTEX_SHADER, vs, d.vertexShader + ".vsh");
        int f;
        try {
            f = compile(GL20C.GL_FRAGMENT_SHADER, fs, d.fragmentShader + ".fsh");
        } catch (GpuException e) {
            GL20C.glDeleteShader(v);
            throw e;
        }
        int p = GL20C.glCreateProgram();
        GL20C.glAttachShader(p, v);
        GL20C.glAttachShader(p, f);
        // The locations the portable source spells out, bound by name (works on GLSL 1.50 and 3.30 alike).
        for (PortableGlsl.Io io : vsIo) {
            if (io.in()) {
                GL20C.glBindAttribLocation(p, io.location(), io.name());
            }
        }
        if (d.numbered()) {
            GL20C.glBindAttribLocation(p, 0, "am_number");
            GL20C.glBindAttribLocation(p, 1, "am_first");
        }
        for (PortableGlsl.Io io : fsIo) {
            if (!io.in()) {
                GL30C.glBindFragDataLocation(p, io.location(), io.name());
            }
        }
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(v);
        GL20C.glDeleteShader(f);
        if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
            String log = GL20C.glGetProgramInfoLog(p);
            GL20C.glDeleteProgram(p);
            throw new GpuException("pipeline " + d.name + " did not link: " + log.strip());
        }
        return p;
    }

    static int compile(int type, String src, String name) {
        int s = GL20C.glCreateShader(type);
        GL20C.glShaderSource(s, src);
        GL20C.glCompileShader(s);
        if (GL20C.glGetShaderi(s, GL20C.GL_COMPILE_STATUS) == 0) {
            String log = GL20C.glGetShaderInfoLog(s);
            GL20C.glDeleteShader(s);
            throw new GpuException(name + " did not compile: " + log.strip());
        }
        return s;
    }

    static int mode(PipelineDesc.Topology t) {
        return switch (t) {
            case POINTS -> GL11C.GL_POINTS;
            case LINES -> GL11C.GL_LINES;
            case LINE_STRIP -> GL11C.GL_LINE_STRIP;
            case TRIANGLES -> GL11C.GL_TRIANGLES;
            case TRIANGLE_STRIP -> GL11C.GL_TRIANGLE_STRIP;
            case TRIANGLE_FAN -> GL11C.GL_TRIANGLE_FAN;
        };
    }

    static int factor(PipelineDesc.Factor f) {
        return switch (f) {
            case ZERO -> GL11C.GL_ZERO;
            case ONE -> GL11C.GL_ONE;
            case SRC_COLOR -> GL11C.GL_SRC_COLOR;
            case ONE_MINUS_SRC_COLOR -> GL11C.GL_ONE_MINUS_SRC_COLOR;
            case DST_COLOR -> GL11C.GL_DST_COLOR;
            case ONE_MINUS_DST_COLOR -> GL11C.GL_ONE_MINUS_DST_COLOR;
            case SRC_ALPHA -> GL11C.GL_SRC_ALPHA;
            case ONE_MINUS_SRC_ALPHA -> GL11C.GL_ONE_MINUS_SRC_ALPHA;
            case DST_ALPHA -> GL11C.GL_DST_ALPHA;
            case ONE_MINUS_DST_ALPHA -> GL11C.GL_ONE_MINUS_DST_ALPHA;
        };
    }

    static int op(PipelineDesc.Op o) {
        return switch (o) {
            case ADD -> GL14C.GL_FUNC_ADD;
            case SUBTRACT -> GL14C.GL_FUNC_SUBTRACT;
            case REVERSE_SUBTRACT -> GL14C.GL_FUNC_REVERSE_SUBTRACT;
            case MIN -> GL14C.GL_MIN;
            case MAX -> GL14C.GL_MAX;
        };
    }

    static int compare(PipelineDesc.CompareOp c) {
        return switch (c) {
            case ALWAYS -> GL11C.GL_ALWAYS;
            case NEVER -> GL11C.GL_NEVER;
            case LESS -> GL11C.GL_LESS;
            case LESS_EQUAL -> GL11C.GL_LEQUAL;
            case EQUAL -> GL11C.GL_EQUAL;
            case NOT_EQUAL -> GL11C.GL_NOTEQUAL;
            case GREATER -> GL11C.GL_GREATER;
            case GREATER_EQUAL -> GL11C.GL_GEQUAL;
        };
    }

    @Override
    public PipelineDesc desc() {
        return desc;
    }

    @Override
    public void close() {
        GL30C.glDeleteVertexArrays(vao);
        if (--shared.refs == 0) {
            PROGRAMS.remove(shared.key);
            GL20C.glDeleteProgram(program);
        }
    }
}
