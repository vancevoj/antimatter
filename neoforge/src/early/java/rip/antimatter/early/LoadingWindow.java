package rip.antimatter.early;

import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.opengl.GL32C.*;

/**
 * {@link GlowLoading} in the window before the game, where no home screen can be shown: in place of FML's red picture. Needs the window's
 * context on the calling thread, and changes the state of GL; whoever draws while the game has the window puts it back.
 */
final class LoadingWindow implements Glow.Canvas {
    private static final int VERTEX = 12;

    final GlowLoading look = new GlowLoading();
    private final long start = System.nanoTime();
    private final int program, vao, vbo;
    private ByteBuffer corners = MemoryUtil.memAlloc(4096 * 6 * VERTEX);
    private int count;
    private float w, h;

    static boolean wanted() {
        return !"minecraft".equalsIgnoreCase(EarlySettings.get(VideoPages.LOADING));
    }

    LoadingWindow() throws IOException {
        Tint.saved(EarlySettings.get(Tint.KEY));
        int v = shader(GL_VERTEX_SHADER, "loading.vsh"), f = shader(GL_FRAGMENT_SHADER, "loading.fsh");
        program = glCreateProgram();
        glAttachShader(program, v);
        glAttachShader(program, f);
        glBindAttribLocation(program, 0, "Position");
        glBindAttribLocation(program, 1, "Color");
        glLinkProgram(program);
        glDeleteShader(v);
        glDeleteShader(f);
        if (glGetProgrami(program, GL_LINK_STATUS) == 0) throw new IOException("the program: " + glGetProgramInfoLog(program));
        vao = glGenVertexArrays();
        vbo = glGenBuffers();
        int before = glGetInteger(GL_VERTEX_ARRAY_BINDING), array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, VERTEX, 0);
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 4, GL_UNSIGNED_BYTE, true, VERTEX, 8);
        glBindVertexArray(before);
        glBindBuffer(GL_ARRAY_BUFFER, array);
    }

    /** One of the shaders of assets/antimatter/shaders/gpu; the build puts these two here as well. Told to OpenGL as gpu/PortableGlsl does it. */
    private static int shader(int kind, String file) throws IOException {
        String text;
        try (InputStream in = LoadingWindow.class.getResourceAsStream("/antimatter-loading/" + file)) {
            if (in == null) throw new IOException(file + " is missing");
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        int s = glCreateShader(kind);
        glShaderSource(s, text.replaceFirst("version 330", "version 150").replaceAll("(?m)^(#extension .*|layout\\(location = \\d+\\) )", ""));
        glCompileShader(s);
        if (glGetShaderi(s, GL_COMPILE_STATUS) == 0) throw new IOException(file + ": " + glGetShaderInfoLog(s));
        return s;
    }

    /** The next picture into the window, of w by h pixels. */
    void draw(int w, int h) {
        double t = (System.nanoTime() - start) / 1e9;
        this.w = w;
        this.h = h;
        corners.clear();
        count = 0;
        look.draw(this, w, h, (float) (.5 * t / (t + 8)), 1, "true".equals(Instant.option("hideLightningFlashes", "false")));   // nobody counts before the game does
        corners.flip();
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, 0);
        glViewport(0, 0, w, h);
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_COLOR_LOGIC_OP);
        glColorMask(true, true, true, true);
        glClearColor(0, 0, 0, 1);
        glClear(GL_COLOR_BUFFER_BIT);
        glEnable(GL_BLEND);
        glBlendEquation(GL_FUNC_ADD);
        glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        glUseProgram(program);
        glBindVertexArray(vao);
        glBindBuffer(GL_ARRAY_BUFFER, vbo);
        glBufferData(GL_ARRAY_BUFFER, corners, GL_STREAM_DRAW);
        glDrawArrays(GL_TRIANGLES, 0, count);
    }

    void delete() {
        glDeleteProgram(program);
        glDeleteVertexArrays(vao);
        glDeleteBuffers(vbo);
        MemoryUtil.memFree(corners);
        corners = null;
    }

    @Override
    public void quad(float x0, float y0, float x1, float y1, int tl, int tr, int bl, int br) {
        if (corners.remaining() < 6 * VERTEX) corners = MemoryUtil.memRealloc(corners, corners.capacity() * 2);
        corner(x0, y0, Tint.light(tl));
        corner(x0, y1, Tint.light(bl));
        corner(x1, y1, Tint.light(br));
        corner(x1, y1, Tint.light(br));
        corner(x1, y0, Tint.light(tr));
        corner(x0, y0, Tint.light(tl));
        count += 6;
    }

    private void corner(float x, float y, int c) {
        corners.putFloat(x / w * 2 - 1).putFloat(1 - y / h * 2).put((byte) (c >> 16)).put((byte) (c >> 8)).put((byte) c).put((byte) (c >>> 24));
    }

    @Override
    public void text(String s, float x, float y, float scale, int argb) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int width(String s) {
        return 0;
    }

    @Override
    public float pixel() {
        return 1;
    }
}
