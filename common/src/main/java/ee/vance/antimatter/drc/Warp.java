package ee.vance.antimatter.drc;

import org.joml.Matrix3f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.system.MemoryStack;

import java.nio.FloatBuffer;

/**
 * GL side of the display-rate camera: the copies of the world layer and of the finished frame, the warp composite
 * and an exact raw save and restore of every piece of GL state it touches.
 *
 * <p>Everything here uses raw GL, never GlStateManager: state caches in other mods (Iris skips "redundant" binds,
 * Sodium caches buffer bindings) must never see DRC's own binds, and the restore puts back exactly what GL had, read
 * from GL itself. GL 3.2 core. Render thread only.
 */
final class Warp {
    static final String VERTEX = """
            #version 150
            void main() {
                vec2 p = vec2((gl_VertexID << 1) & 2, gl_VertexID & 2);
                gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);
            }
            """;
    static final String FRAGMENT = """
            #version 150
            uniform sampler2D uFrame;
            uniform sampler2D uWorld;
            uniform sampler2D uVignette;
            uniform mat3 uWarp;
            uniform vec4 uVig;
            uniform vec2 uSize;
            out vec4 fragColor;
            void main() {
                ivec2 px = ivec2(gl_FragCoord.xy);
                vec4 v = texelFetch(uFrame, px, 0);
                vec3 w0 = texelFetch(uWorld, px, 0).rgb;
                vec2 ndc = gl_FragCoord.xy / uSize * 2.0 - 1.0;
                vec3 h = uWarp * vec3(ndc, 1.0);
                vec2 src = h.z > 1e-6 ? h.xy / h.z : ndc;
                vec2 uv = clamp(src * 0.5 + 0.5, 0.5 / uSize, 1.0 - 0.5 / uSize);
                vec3 w1 = texture(uWorld, uv).rgb;
                vec3 g = vec3(v.a);
                if (uVig.a > 0.5) {
                    g *= vec3(1.0) - texture(uVignette, vec2(gl_FragCoord.x / uSize.x, 1.0 - gl_FragCoord.y / uSize.y)).rgb * uVig.rgb;
                }
                fragColor = vec4(clamp(v.rgb + (w1 - w0) * g, 0.0, 1.0), 1.0);
            }
            """;

    // Targets: two world layers (ping-pong) and the last finished frame.
    static final int[] WORLD_TEX = new int[2];
    static final int[] WORLD_FBO = new int[2];
    static int frameTex;
    static int frameFbo;
    static int width;
    static int height;

    private static int program;
    private static int vao;
    private static int uFrame;
    private static int uWorld;
    private static int uVignette;
    private static int uWarp;
    private static int uVig;
    private static int uSize;
    private static boolean ready;

    private Warp() {
    }

    /** Allocates (or resizes) the targets and builds the program. */
    static void ensure(int w, int h) {
        if (!ready) {
            program = link(VERTEX, FRAGMENT);
            uFrame = GL20C.glGetUniformLocation(program, "uFrame");
            uWorld = GL20C.glGetUniformLocation(program, "uWorld");
            uVignette = GL20C.glGetUniformLocation(program, "uVignette");
            uWarp = GL20C.glGetUniformLocation(program, "uWarp");
            uVig = GL20C.glGetUniformLocation(program, "uVig");
            uSize = GL20C.glGetUniformLocation(program, "uSize");
            vao = GL30C.glGenVertexArrays();
            ready = true;
        }
        if (w == width && h == height && frameTex != 0) {
            return;
        }
        free();
        width = w;
        height = h;
        int prevTex = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int prevRead = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            for (int i = 0; i < 2; i++) {
                WORLD_TEX[i] = texture(w, h, true);
                WORLD_FBO[i] = framebuffer(WORLD_TEX[i]);
            }
            frameTex = texture(w, h, false);
            frameFbo = framebuffer(frameTex);
        } finally {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, prevTex);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, prevRead);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, prevDraw);
        }
    }

    static void free() {
        for (int i = 0; i < 2; i++) {
            if (WORLD_FBO[i] != 0) {
                GL30C.glDeleteFramebuffers(WORLD_FBO[i]);
                GL11C.glDeleteTextures(WORLD_TEX[i]);
                WORLD_FBO[i] = 0;
                WORLD_TEX[i] = 0;
            }
        }
        if (frameFbo != 0) {
            GL30C.glDeleteFramebuffers(frameFbo);
            GL11C.glDeleteTextures(frameTex);
            frameFbo = 0;
            frameTex = 0;
        }
        width = 0;
        height = 0;
    }

    private static int texture(int w, int h, boolean linear) {
        int t = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, t);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, w, h, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, (java.nio.ByteBuffer) null);
        int f = linear ? GL11C.GL_LINEAR : GL11C.GL_NEAREST;
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, f);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, f);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL13C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL13C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL30C.GL_TEXTURE_MAX_LEVEL, 0);
        return t;
    }

    private static int framebuffer(int tex) {
        int fb = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fb);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, tex, 0);
        int status = GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER);
        if (status != GL30C.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("DRC framebuffer incomplete: 0x" + Integer.toHexString(status));
        }
        return fb;
    }

    private static int link(String vs, String fs) {
        int v = shader(GL20C.GL_VERTEX_SHADER, vs);
        int f = shader(GL20C.GL_FRAGMENT_SHADER, fs);
        int p = GL20C.glCreateProgram();
        GL20C.glAttachShader(p, v);
        GL20C.glAttachShader(p, f);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(v);
        GL20C.glDeleteShader(f);
        if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("DRC warp program: " + GL20C.glGetProgramInfoLog(p));
        }
        return p;
    }

    private static int shader(int type, String src) {
        int s = GL20C.glCreateShader(type);
        GL20C.glShaderSource(s, src);
        GL20C.glCompileShader(s);
        if (GL20C.glGetShaderi(s, GL20C.GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("DRC warp shader: " + GL20C.glGetShaderInfoLog(s));
        }
        return s;
    }

    // ------------------------------------------------------------------ copies

    /** Colour of {@code fromFbo} into {@code toFbo}, 1:1. Restores bindings and scissor. */
    static void copy(int fromFbo, int toFbo, int w, int h) {
        int read = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        int draw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean scissor = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
        if (scissor) {
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
        }
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, fromFbo);
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, toFbo);
        GL30C.glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, read);
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, draw);
        if (scissor) {
            GL11C.glEnable(GL11C.GL_SCISSOR_TEST);
        }
    }

    /** Sets the alpha channel of {@code fbo} to 1 (the world fully visible), colour untouched. */
    static void clearAlpha(int fbo) {
        int draw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        boolean scissor = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            FloatBuffer clear = stack.mallocFloat(4);
            GL11C.glGetFloatv(GL11C.GL_COLOR_CLEAR_VALUE, clear);
            int[] mask = new int[4];
            GL11C.glGetIntegerv(GL11C.GL_COLOR_WRITEMASK, mask);
            if (scissor) {
                GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            }
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, fbo);
            GL11C.glColorMask(false, false, false, true);
            GL11C.glClearColor(0f, 0f, 0f, 1f);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
            GL11C.glClearColor(clear.get(0), clear.get(1), clear.get(2), clear.get(3));
            GL11C.glColorMask(mask[0] != 0, mask[1] != 0, mask[2] != 0, mask[3] != 0);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, draw);
            if (scissor) {
                GL11C.glEnable(GL11C.GL_SCISSOR_TEST);
            }
        }
    }

    // ------------------------------------------------------------------ composite

    /**
     * Draws the turned frame into the window's back buffer: {@code V + (W(warp(p)) - W(p)) * T * vignette}. Saves and
     * restores every piece of GL state it changes.
     */
    static void composite(int frameTexture, int worldTexture, Matrix3f inverseWarp, boolean vignette, float[] vigColor,
                          int vigTexture, int w, int h, int targetFbo) {
        State s = State.save();
        try {
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, targetFbo);
            GL11C.glViewport(0, 0, w, h);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glDisable(GL11C.GL_DEPTH_TEST);
            GL11C.glDisable(GL11C.GL_BLEND);
            GL11C.glDisable(GL11C.GL_CULL_FACE);
            GL11C.glDisable(GL11C.GL_STENCIL_TEST);
            GL11C.glDisable(GL30C.GL_FRAMEBUFFER_SRGB);
            GL11C.glColorMask(true, true, true, false);
            GL20C.glUseProgram(program);
            GL30C.glBindVertexArray(vao);
            bind(0, frameTexture);
            bind(1, worldTexture);
            bind(2, vignette ? vigTexture : worldTexture);
            GL20C.glUniform1i(uFrame, 0);
            GL20C.glUniform1i(uWorld, 1);
            GL20C.glUniform1i(uVignette, 2);
            try (MemoryStack stack = MemoryStack.stackPush()) {
                FloatBuffer m = stack.mallocFloat(9);
                inverseWarp.get(m);
                GL20C.glUniformMatrix3fv(uWarp, false, m);
            }
            GL20C.glUniform4f(uVig, vigColor[0], vigColor[1], vigColor[2], vignette ? 1f : 0f);
            GL20C.glUniform2f(uSize, w, h);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        } finally {
            s.restore();
        }
    }

    private static void bind(int unit, int tex) {
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        if (org.lwjgl.opengl.GL.getCapabilities().glBindSampler != 0) GL33C.glBindSampler(unit, 0);
    }

    /** Every piece of GL state {@link #composite} changes, read back from GL (cache-agnostic). */
    static final class State {
        private static final State INSTANCE = new State();
        final int[] vp = new int[4];
        final int[] mask = new int[4];
        final int[] tex = new int[3];
        final int[] sampler = new int[3];
        int draw;
        int read;
        int program;
        int vao;
        int active;
        boolean scissor;
        boolean depth;
        boolean blend;
        boolean cull;
        boolean stencil;
        boolean srgb;

        /** Into the shared instance (the composite's own save). */
        static State save() {
            return INSTANCE.fill();
        }

        /** Into a new instance (for callers that run a composite before they restore). */
        static State fresh() {
            return new State().fill();
        }

        private State fill() {
            State s = this;
            s.draw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
            s.read = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
            GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, s.vp);
            GL11C.glGetIntegerv(GL11C.GL_COLOR_WRITEMASK, s.mask);
            s.scissor = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
            s.depth = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
            s.blend = GL11C.glIsEnabled(GL11C.GL_BLEND);
            s.cull = GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
            s.stencil = GL11C.glIsEnabled(GL11C.GL_STENCIL_TEST);
            s.srgb = GL11C.glIsEnabled(GL30C.GL_FRAMEBUFFER_SRGB);
            s.program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
            s.vao = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
            s.active = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
            for (int i = 0; i < 3; i++) {
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + i);
                s.tex[i] = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
                if (org.lwjgl.opengl.GL.getCapabilities().glBindSampler != 0) s.sampler[i] = GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
            }
            GL13C.glActiveTexture(s.active);
            return s;
        }

        void restore() {
            for (int i = 0; i < 3; i++) {
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + i);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex[i]);
                if (org.lwjgl.opengl.GL.getCapabilities().glBindSampler != 0) GL33C.glBindSampler(i, sampler[i]);
            }
            GL13C.glActiveTexture(active);
            GL30C.glBindVertexArray(vao);
            GL20C.glUseProgram(program);
            GL11C.glColorMask(mask[0] != 0, mask[1] != 0, mask[2] != 0, mask[3] != 0);
            en(GL30C.GL_FRAMEBUFFER_SRGB, srgb);
            en(GL11C.GL_STENCIL_TEST, stencil);
            en(GL11C.GL_CULL_FACE, cull);
            en(GL11C.GL_BLEND, blend);
            en(GL11C.GL_DEPTH_TEST, depth);
            en(GL11C.GL_SCISSOR_TEST, scissor);
            GL11C.glViewport(vp[0], vp[1], vp[2], vp[3]);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, read);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, draw);
        }

        private static void en(int cap, boolean on) {
            if (on) {
                GL11C.glEnable(cap);
            } else {
                GL11C.glDisable(cap);
            }
        }
    }
}
