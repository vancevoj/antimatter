package ee.vance.antimatter.drc;

import org.joml.Matrix3f;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL14C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;

/**
 * Runtime proof, once per session, on this driver, before DRC touches a real frame:
 * <ol>
 *   <li>Layering is exact: the same blended draws (opaque, over, premultiplied over, additive, glint-like, vanilla's
 *       separate default) into two identical targets, one as requested, one through {@link Layering#mapped}, give
 *       bit-identical colour, and the second target's alpha is the world transmittance the composite expects.</li>
 *   <li>The composite at zero turn returns the frame unchanged, bit for bit.</li>
 *   <li>No GL error.</li>
 * </ol>
 * Every piece of GL state it touches is read before and put back after, with raw GL.
 */
final class SelfTest {
    private static final int S = 64;
    private static final String VS = Warp.VERTEX;
    private static final String FS = """
            #version 150
            uniform vec4 uColor;
            out vec4 fragColor;
            void main() { fragColor = uColor; }
            """;

    private record Draw(boolean blend, int src, int dst, int srcA, int dstA, float r, float g, float b, float a,
                        int x, int y, int w, int h) {
    }

    private static final Draw[] DRAWS = {
            new Draw(false, GL11C.GL_ONE, GL11C.GL_ZERO, GL11C.GL_ONE, GL11C.GL_ZERO, 0.9f, 0.1f, 0.3f, 0.6f, 0, 0, 32, 64),
            new Draw(true, GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA, GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA,
                    0.1f, 0.8f, 0.2f, 0.37f, 16, 0, 48, 48),
            new Draw(true, GL11C.GL_ONE, GL11C.GL_ONE, GL11C.GL_ONE, GL11C.GL_ONE, 0.2f, 0.1f, 0.05f, 0.5f, 8, 8, 40, 40),
            new Draw(true, GL11C.GL_ONE, GL11C.GL_ONE_MINUS_SRC_ALPHA, GL11C.GL_ONE, GL11C.GL_ONE_MINUS_SRC_ALPHA,
                    0.15f, 0.1f, 0.05f, 0.5f, 24, 24, 40, 40),
            new Draw(true, GL11C.GL_SRC_COLOR, GL11C.GL_ONE, GL11C.GL_SRC_COLOR, GL11C.GL_ONE, 0.4f, 0.3f, 0.2f, 1f, 4, 30, 30, 30),
            new Draw(true, GL11C.GL_SRC_ALPHA, GL11C.GL_ONE_MINUS_SRC_ALPHA, GL11C.GL_ONE, GL11C.GL_ONE_MINUS_SRC_ALPHA,
                    0.7f, 0.7f, 0.1f, 0.81f, 40, 10, 24, 50),
    };

    private SelfTest() {
    }

    /** Null when everything holds, else what failed. */
    static String run() {
        while (GL11C.glGetError() != GL11C.GL_NO_ERROR) {
            // older errors belong to someone else
        }
        // Save what this test touches.
        Warp.State saved = Warp.State.fresh();
        boolean blend = GL11C.glIsEnabled(GL11C.GL_BLEND);
        int bSrc = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_RGB);
        int bDst = GL11C.glGetInteger(GL14C.GL_BLEND_DST_RGB);
        int bSrcA = GL11C.glGetInteger(GL14C.GL_BLEND_SRC_ALPHA);
        int bDstA = GL11C.glGetInteger(GL14C.GL_BLEND_DST_ALPHA);
        int eqRgb = GL11C.glGetInteger(GL20C.GL_BLEND_EQUATION_RGB);
        int eqA = GL11C.glGetInteger(GL20C.GL_BLEND_EQUATION_ALPHA);
        float[] clear = new float[4];
        GL11C.glGetFloatv(GL11C.GL_COLOR_CLEAR_VALUE, clear);
        int prevTex = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int[] tex = new int[4];
        int[] fbo = new int[4];
        int program = 0;
        int vao = 0;
        ByteBuffer a = MemoryUtil.memAlloc(S * S * 4);
        ByteBuffer b = MemoryUtil.memAlloc(S * S * 4);
        ByteBuffer c = MemoryUtil.memAlloc(S * S * 4);
        try {
            Warp.ensure(Math.max(Warp.width, 1), Math.max(Warp.height, 1));
            for (int i = 0; i < 4; i++) {
                tex[i] = GL11C.glGenTextures();
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex[i]);
                GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA8, S, S, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, (ByteBuffer) null);
                int f = i == 3 ? GL11C.GL_LINEAR : GL11C.GL_NEAREST;
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, f);
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, f);
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL13C.GL_CLAMP_TO_EDGE);
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL13C.GL_CLAMP_TO_EDGE);
                GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL30C.GL_TEXTURE_MAX_LEVEL, 0);
                fbo[i] = GL30C.glGenFramebuffers();
                GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo[i]);
                GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, tex[i], 0);
                if (GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER) != GL30C.GL_FRAMEBUFFER_COMPLETE) {
                    return "test target incomplete";
                }
            }
            program = link();
            int uColor = GL20C.glGetUniformLocation(program, "uColor");
            vao = GL30C.glGenVertexArrays();
            GL20C.glUseProgram(program);
            GL30C.glBindVertexArray(vao);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glDisable(GL11C.GL_DEPTH_TEST);
            GL11C.glDisable(GL11C.GL_CULL_FACE);
            GL11C.glDisable(GL11C.GL_STENCIL_TEST);
            GL11C.glDisable(GL30C.GL_FRAMEBUFFER_SRGB);
            GL11C.glColorMask(true, true, true, true);
            // World stand-in for the composite (texture 3): any content.
            GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo[3]);
            GL11C.glViewport(0, 0, S, S);
            GL11C.glClearColor(0.33f, 0.66f, 0.12f, 1f);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
            // A as requested, B through the layering map.
            for (int pass = 0; pass < 2; pass++) {
                GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fbo[pass]);
                GL11C.glViewport(0, 0, S, S);
                GL11C.glClearColor(0.2f, 0.5f, 0.7f, pass == 0 ? 0.3f : 1f);
                GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
                for (Draw d : DRAWS) {
                    if (pass == 0) {
                        if (d.blend) {
                            GL11C.glEnable(GL11C.GL_BLEND);
                            GL14C.glBlendFuncSeparate(d.src, d.dst, d.srcA, d.dstA);
                            GL14C.glBlendEquation(GL14C.GL_FUNC_ADD);
                        } else {
                            GL11C.glDisable(GL11C.GL_BLEND);
                        }
                    } else {
                        int[] m = Layering.mapped(d.blend, d.src, d.dst, GL14C.GL_FUNC_ADD, Layering.SPECIAL_NONE);
                        GL11C.glEnable(GL11C.GL_BLEND);
                        GL14C.glBlendFuncSeparate(m[0], m[1], m[2], m[3]);
                        GL20C.glBlendEquationSeparate(m[4], GL14C.GL_FUNC_ADD);
                    }
                    GL11C.glViewport(d.x, d.y, d.w, d.h);
                    GL20C.glUniform4f(uColor, d.r, d.g, d.b, d.a);
                    GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
                }
            }
            GL11C.glDisable(GL11C.GL_BLEND);
            read(fbo[0], a);
            read(fbo[1], b);
            int colourDiffs = 0;
            int alphaOff = 0;
            for (int y = 0; y < S; y++) {
                for (int x = 0; x < S; x++) {
                    int i = (y * S + x) * 4;
                    for (int ch = 0; ch < 3; ch++) {
                        if (a.get(i + ch) != b.get(i + ch)) {
                            colourDiffs++;
                        }
                    }
                    double t = expectedT(x, y);
                    if (Math.abs((b.get(i + 3) & 0xFF) / 255.0 - t) > 3.5 / 255.0) {
                        alphaOff++;
                    }
                }
            }
            if (colourDiffs > 0) {
                return colourDiffs + " colour values differ between requested and layered blending";
            }
            if (alphaOff > 0) {
                return alphaOff + " pixels carry a wrong world transmittance";
            }
            // Composite at zero turn into C: must equal B's colour exactly.
            Warp.composite(tex[1], tex[3], new Matrix3f(), false, new float[3], tex[3], S, S, fbo[2]);
            read(fbo[2], c);
            int compDiffs = 0;
            for (int i = 0; i < S * S * 4; i += 4) {
                for (int ch = 0; ch < 3; ch++) {
                    if (b.get(i + ch) != c.get(i + ch)) {
                        compDiffs++;
                    }
                }
            }
            if (compDiffs > 0) {
                return compDiffs + " colour values changed by the composite at zero turn";
            }
            int err = GL11C.glGetError();
            if (err != GL11C.GL_NO_ERROR) {
                return "GL error 0x" + Integer.toHexString(err);
            }
            return null;
        } catch (Throwable t) {
            return "exception " + t;
        } finally {
            MemoryUtil.memFree(a);
            MemoryUtil.memFree(b);
            MemoryUtil.memFree(c);
            for (int i = 0; i < 4; i++) {
                if (fbo[i] != 0) {
                    GL30C.glDeleteFramebuffers(fbo[i]);
                }
                if (tex[i] != 0) {
                    GL11C.glDeleteTextures(tex[i]);
                }
            }
            if (program != 0) {
                GL20C.glDeleteProgram(program);
            }
            if (vao != 0) {
                GL30C.glDeleteVertexArrays(vao);
            }
            GL11C.glClearColor(clear[0], clear[1], clear[2], clear[3]);
            GL14C.glBlendFuncSeparate(bSrc, bDst, bSrcA, bDstA);
            GL20C.glBlendEquationSeparate(eqRgb, eqA);
            if (blend) {
                GL11C.glEnable(GL11C.GL_BLEND);
            } else {
                GL11C.glDisable(GL11C.GL_BLEND);
            }
            GL13C.glActiveTexture(saved.active);
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, prevTex);
            saved.restore();
        }
    }

    /** World transmittance the layered target should hold at (x, y). */
    private static double expectedT(int x, int y) {
        double t = 1;
        for (Draw d : DRAWS) {
            if (x < d.x || y < d.y || x >= d.x + d.w || y >= d.y + d.h) {
                continue;
            }
            if (!d.blend) {
                t = 0;
                continue;
            }
            t *= switch (d.dst) {
                case GL11C.GL_ZERO -> 0;
                case GL11C.GL_ONE_MINUS_SRC_ALPHA -> 1 - d.a;
                case GL11C.GL_SRC_ALPHA -> d.a;
                default -> 1;
            };
        }
        return t;
    }

    private static void read(int fb, ByteBuffer out) {
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, fb);
        GL11C.glReadPixels(0, 0, S, S, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, out);
    }

    private static int link() {
        int v = GL20C.glCreateShader(GL20C.GL_VERTEX_SHADER);
        GL20C.glShaderSource(v, VS);
        GL20C.glCompileShader(v);
        int f = GL20C.glCreateShader(GL20C.GL_FRAGMENT_SHADER);
        GL20C.glShaderSource(f, FS);
        GL20C.glCompileShader(f);
        int p = GL20C.glCreateProgram();
        GL20C.glAttachShader(p, v);
        GL20C.glAttachShader(p, f);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(v);
        GL20C.glDeleteShader(f);
        if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException(GL20C.glGetProgramInfoLog(p));
        }
        return p;
    }
}
