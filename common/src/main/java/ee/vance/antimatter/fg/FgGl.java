package ee.vance.antimatter.fg;

import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWNativeGLX;
import org.lwjgl.glfw.GLFWNativeX11;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL13C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL20C;
import org.lwjgl.opengl.GL30C;
import org.lwjgl.opengl.GL31C;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GL33C;
import org.lwjgl.opengl.GL42C;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLX;
import org.lwjgl.opengl.GLX13;
import org.lwjgl.opengl.GLXEXTSwapControl;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.charset.StandardCharsets;

/**
 * The GL backend of frame generation, and the only class of it that calls GL. Everything else talks in terms a
 * Vulkan backend can serve later (renderpearl on Minecraft 26.x): slots of images per real frame, passes with a
 * parameter block, a target to draw into.
 *
 * <p>Per real frame (slot): world colour (the HUD-less layer), depth copy (R32F), entity velocity (RGBA16F), the
 * finished frame with the world's transmittance in alpha, and optionally motion vectors (RG16F, pixels to the
 * previous frame). Per generated frame: each source reprojected to the target time (colour + depth), then one combine
 * pass into the target. Two reprojection paths: GL 4.3 compute (forward splat, nearest wins by an atomic minimum) and
 * GL 3.3 fragment (backward search). Every piece of GL state a pass touches is read from GL before and put back
 * after, with raw GL (other mods cache state; see the DRC notes). Render thread only.
 */
public final class FgGl {
    /** Real frames kept: two shown from, one being rendered, one handed to the present thread and not taken yet. */
    public static final int SLOTS = 4;
    static final int UBO_BINDING = 7;

    // Per slot.
    static final int[] WORLD = new int[SLOTS];
    static final int[] DEPTH = new int[SLOTS];
    static final int[] VEL = new int[SLOTS];
    static final int[] FINAL = new int[SLOTS];
    static final int[] MOTION = new int[SLOTS];
    private static final int[] WORLD_FBO = new int[SLOTS];
    private static final int[] DEPTH_FBO = new int[SLOTS];
    private static final int[] VEL_FBO = new int[SLOTS];
    private static final int[] FINAL_FBO = new int[SLOTS];
    private static final int[] MOTION_FBO = new int[SLOTS];
    // Reprojected sources.
    private static final int[] SRC_COLOR = new int[2];
    private static final int[] SRC_DEPTH = new int[2];
    private static final int[] SRC_Z = new int[2];
    /** Bumped whenever the shared textures are (re)allocated: each context rebuilds its framebuffers then. */
    static volatile int allocGen;
    static int width;
    static int height;

    private static int pDepth;
    private static int pEntity;
    private static int pMotion;
    private static int pGather;
    private static int pCombine;
    private static int pSplatDepth;
    private static int pSplatColor;
    private static int boxVao;
    private static int boxVbo;

    /**
     * Objects GL does not share between contexts (vertex arrays, framebuffers), plus the parameter buffer and the hole
     * query, one set per context: the game's render context and the present thread's context. Textures, buffers,
     * programs and sync objects are shared.
     */
    static final class Ctx {
        int vao;
        int ubo;
        int query;
        boolean queryPending;
        long lastHoles = -1;
        final int[] srcFbo = new int[2];
        final int[] srcZFbo = new int[2];
        int readFbo;
        int gen = -1;
    }

    static final Ctx RENDER = new Ctx();
    static final Ctx PRESENT = new Ctx();
    /** The present thread (its GL calls use {@link #PRESENT}). */
    static volatile Thread presentThread;

    static Ctx ctx() {
        return Thread.currentThread() == presentThread ? PRESENT : RENDER;
    }

    /** Per-context objects for the calling thread's context. */
    static void initCtx(Ctx c) {
        c.vao = GL30C.glGenVertexArrays();
        c.ubo = GL15C.glGenBuffers();
        int prevUbo = GL11C.glGetInteger(GL31C.GL_UNIFORM_BUFFER_BINDING);
        GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, c.ubo);
        GL15C.glBufferData(GL31C.GL_UNIFORM_BUFFER, 512, GL15C.GL_STREAM_DRAW);
        GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, prevUbo);
        c.query = GL15C.glGenQueries();
        c.readFbo = GL30C.glGenFramebuffers();
    }

    /** The context's framebuffers for the reprojected sources, rebuilt after the shared textures changed. */
    private static Ctx fbos() {
        Ctx c = ctx();
        if (c.gen != allocGen) {
            int prevDraw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
            int prevRead = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
            for (int s = 0; s < 2; s++) {
                if (c.srcFbo[s] != 0) {
                    GL30C.glDeleteFramebuffers(c.srcFbo[s]);
                    GL30C.glDeleteFramebuffers(c.srcZFbo[s]);
                }
                c.srcFbo[s] = fbo(SRC_COLOR[s], SRC_DEPTH[s]);
                c.srcZFbo[s] = fbo(SRC_Z[s], 0);
            }
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, prevDraw);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, prevRead);
            c.gen = allocGen;
        }
        return c;
    }
    private static boolean ready;
    static boolean compute;
    static boolean bindingQualifier;
    private static String why = "";

    private FgGl() {
    }

    // ------------------------------------------------------------------ setup

    /** Null when the backend can run here (GL 3.3 at least), else why not. */
    static String init() {
        if (ready) {
            return null;
        }
        var caps = GL.getCapabilities();
        if (!caps.OpenGL33) {
            why = "needs GL 3.3";
            return why;
        }
        compute = caps.OpenGL43;
        bindingQualifier = caps.GL_ARB_shading_language_420pack;
        pDepth = program("depth_copy", "fullscreen.vert", null, "depth_copy.frag");
        pEntity = program("entity", "entity.vert", null, "entity.frag");
        pMotion = program("motion", "fullscreen.vert", null, "motion.frag");
        pGather = program("gather", "fullscreen.vert", "reproject.glsl", "gather.frag");
        pCombine = program("combine", "fullscreen.vert", null, "combine.frag");
        if (compute) {
            try {
                pSplatDepth = computeProgram("splat_depth.comp");
                pSplatColor = computeProgram("splat_color.comp");
            } catch (RuntimeException e) {
                compute = false;
                why = "compute path off: " + e.getMessage();
            }
        }
        initCtx(RENDER);
        boxVao = GL30C.glGenVertexArrays();
        boxVbo = GL15C.glGenBuffers();
        int prevVao = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
        int prevBuf = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        GL30C.glBindVertexArray(boxVao);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, boxVbo);
        for (int a = 0; a < 3; a++) {
            GL20C.glEnableVertexAttribArray(a);
            GL20C.glVertexAttribPointer(a, 3, GL11C.GL_FLOAT, false, 36, a * 12L);
            GL33C.glVertexAttribDivisor(a, 1);
        }
        GL30C.glBindVertexArray(prevVao);
        GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, prevBuf);
        ready = true;
        return null;
    }

    static String why() {
        return why;
    }

    private static String source(String name) {
        try (InputStream in = FgGl.class.getResourceAsStream("/assets/antimatter/shaders/fg/" + name)) {
            if (in == null) {
                throw new IllegalStateException("missing shader " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String header(String version, boolean isCompute) {
        StringBuilder sb = new StringBuilder(version).append('\n');
        if (!isCompute && !bindingQualifier) {
            sb.append("#define BINDING(n)\n");
        } else {
            if (!isCompute && !version.contains("4")) {
                sb.append("#extension GL_ARB_shading_language_420pack : require\n");
            }
            sb.append("#define BINDING(n) layout(binding = n)\n");
        }
        if (isCompute) {
            sb.append("#define COMPUTE 1\n");
        }
        return sb.append(source("common.glsl")).append('\n').toString();
    }

    private static int program(String name, String vs, String include, String fs) {
        String head = header("#version 330 core", false);
        int v = shader(GL20C.GL_VERTEX_SHADER, head + source(vs), name);
        int f = shader(GL20C.GL_FRAGMENT_SHADER, head + (include == null ? "" : source(include) + "\n") + source(fs), name);
        int p = GL20C.glCreateProgram();
        GL20C.glAttachShader(p, v);
        GL20C.glAttachShader(p, f);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(v);
        GL20C.glDeleteShader(f);
        if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("frame generation program " + name + ": " + GL20C.glGetProgramInfoLog(p));
        }
        bindings(p);
        return p;
    }

    private static int computeProgram(String cs) {
        String src = header("#version 430 core", true) + source("reproject.glsl") + "\n" + source(cs);
        int c = shader(GL43C.GL_COMPUTE_SHADER, src, cs);
        int p = GL20C.glCreateProgram();
        GL20C.glAttachShader(p, c);
        GL20C.glLinkProgram(p);
        GL20C.glDeleteShader(c);
        if (GL20C.glGetProgrami(p, GL20C.GL_LINK_STATUS) == 0) {
            throw new IllegalStateException(cs + ": " + GL20C.glGetProgramInfoLog(p));
        }
        bindings(p);
        return p;
    }

    /** The same units the BINDING qualifiers name, set through the API too (drivers without the qualifier). */
    private static void bindings(int p) {
        int block = GL31C.glGetUniformBlockIndex(p, "Params");
        if (block != GL31C.GL_INVALID_INDEX) {
            GL31C.glUniformBlockBinding(p, block, UBO_BINDING);
        }
        int prev = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
        GL20C.glUseProgram(p);
        String[][] units = {
                {"uDepth", "0"}, {"uColor", "1"}, {"uVel", "2"},
                {"uC0", "0"}, {"uZ0", "1"}, {"uC1", "2"}, {"uZ1", "3"}, {"uHudV", "4"}, {"uHudW", "5"}, {"uVignette", "6"}};
        for (String[] u : units) {
            int loc = GL20C.glGetUniformLocation(p, u[0]);
            if (loc >= 0) {
                GL20C.glUniform1i(loc, Integer.parseInt(u[1]));
            }
        }
        GL20C.glUseProgram(prev);
    }

    private static int shader(int type, String src, String name) {
        int s = GL20C.glCreateShader(type);
        GL20C.glShaderSource(s, src);
        GL20C.glCompileShader(s);
        if (GL20C.glGetShaderi(s, GL20C.GL_COMPILE_STATUS) == 0) {
            String log = GL20C.glGetShaderInfoLog(s);
            GL20C.glDeleteShader(s);
            throw new IllegalStateException(name + ": " + log);
        }
        return s;
    }

    /** Allocates (or resizes) every target. */
    static void ensure(int w, int h) {
        if (w == width && h == height && WORLD[0] != 0) {
            return;
        }
        free();
        width = w;
        height = h;
        int prevTex = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int prevRead = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        int prevDraw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        try {
            for (int i = 0; i < SLOTS; i++) {
                WORLD[i] = tex(GL11C.GL_RGBA8, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, true);
                DEPTH[i] = tex(GL30C.GL_R32F, GL11C.GL_RED, GL11C.GL_FLOAT, false);
                VEL[i] = tex(GL30C.GL_RGBA16F, GL11C.GL_RGBA, GL11C.GL_FLOAT, false);
                FINAL[i] = tex(GL11C.GL_RGBA8, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, false);
                MOTION[i] = tex(GL30C.GL_RG16F, GL30C.GL_RG, GL11C.GL_FLOAT, false);
                WORLD_FBO[i] = fbo(WORLD[i], 0);
                DEPTH_FBO[i] = fbo(DEPTH[i], 0);
                VEL_FBO[i] = fbo(VEL[i], 0);
                FINAL_FBO[i] = fbo(FINAL[i], 0);
                MOTION_FBO[i] = fbo(MOTION[i], 0);
            }
            for (int s = 0; s < 2; s++) {
                SRC_COLOR[s] = tex(GL11C.GL_RGBA8, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, false);
                SRC_DEPTH[s] = tex(GL30C.GL_R32F, GL11C.GL_RED, GL11C.GL_FLOAT, false);
                SRC_Z[s] = tex(GL30C.GL_R32UI, GL30C.GL_RED_INTEGER, GL11C.GL_UNSIGNED_INT, false);
            }
        } finally {
            GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, prevTex);
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, prevRead);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, prevDraw);
        }
        allocGen++;
    }

    static void free() {
        int[][] texs = {WORLD, DEPTH, VEL, FINAL, MOTION, SRC_COLOR, SRC_DEPTH, SRC_Z};
        int[][] fbos = {WORLD_FBO, DEPTH_FBO, VEL_FBO, FINAL_FBO, MOTION_FBO};
        for (int[] a : fbos) {
            for (int i = 0; i < a.length; i++) {
                if (a[i] != 0) {
                    GL30C.glDeleteFramebuffers(a[i]);
                    a[i] = 0;
                }
            }
        }
        for (int[] a : texs) {
            for (int i = 0; i < a.length; i++) {
                if (a[i] != 0) {
                    GL11C.glDeleteTextures(a[i]);
                    a[i] = 0;
                }
            }
        }
        width = 0;
        height = 0;
    }

    private static int tex(int internal, int format, int type, boolean linear) {
        int t = GL11C.glGenTextures();
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, t);
        GL11C.glTexImage2D(GL11C.GL_TEXTURE_2D, 0, internal, width, height, 0, format, type, (ByteBuffer) null);
        int f = linear ? GL11C.GL_LINEAR : GL11C.GL_NEAREST;
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MIN_FILTER, f);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_MAG_FILTER, f);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_S, GL13C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL11C.GL_TEXTURE_WRAP_T, GL13C.GL_CLAMP_TO_EDGE);
        GL11C.glTexParameteri(GL11C.GL_TEXTURE_2D, GL30C.GL_TEXTURE_MAX_LEVEL, 0);
        return t;
    }

    private static int fbo(int color0, int color1) {
        int fb = GL30C.glGenFramebuffers();
        GL30C.glBindFramebuffer(GL30C.GL_FRAMEBUFFER, fb);
        GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, color0, 0);
        if (color1 != 0) {
            GL30C.glFramebufferTexture2D(GL30C.GL_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT1, GL11C.GL_TEXTURE_2D, color1, 0);
            GL20C.glDrawBuffers(new int[]{GL30C.GL_COLOR_ATTACHMENT0, GL30C.GL_COLOR_ATTACHMENT1});
        }
        int status = GL30C.glCheckFramebufferStatus(GL30C.GL_FRAMEBUFFER);
        if (status != GL30C.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("frame generation target incomplete: 0x" + Integer.toHexString(status));
        }
        return fb;
    }

    // ------------------------------------------------------------------ capture (once per real frame)

    /** At the split: the world colour and depth of the frame, before the hand clears the depth. */
    static void captureWorld(int slot, int mainFbo, int mainDepthTex) {
        State s = State.save();
        try {
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, mainFbo);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, WORLD_FBO[slot]);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL30C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);
            fullscreenState(DEPTH_FBO[slot]);
            GL20C.glUseProgram(pDepth);
            bindTex(0, mainDepthTex);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
        } finally {
            s.restore();
        }
    }

    /** Entity velocity: {@code boxes} holds n x (min xyz, max xyz, velocity xyz), camera-relative, blocks per second. */
    static void captureEntities(int slot, Matrix4f m, Matrix4f invM, FloatBuffer boxes, int n) {
        State s = State.save();
        try {
            fullscreenState(VEL_FBO[slot]);
            GL11C.glClearColor(0f, 0f, 0f, 0f);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
            if (n > 0) {
                params(m, invM, null, null, size());
                GL20C.glUseProgram(pEntity);
                bindTex(0, DEPTH[slot]);
                GL30C.glBindVertexArray(boxVao);
                GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, boxVbo);
                GL15C.glBufferData(GL15C.GL_ARRAY_BUFFER, boxes, GL15C.GL_STREAM_DRAW);
                GL31C.glDrawArraysInstanced(GL11C.GL_TRIANGLES, 0, 36, n);
            }
        } finally {
            s.restore();
        }
    }

    /** Before the swap: the finished frame with the world's transmittance in alpha. */
    static void captureFinal(int slot, int mainFbo) {
        State s = State.save();
        try {
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, mainFbo);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, FINAL_FBO[slot]);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL30C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);
        } finally {
            s.restore();
        }
    }

    // ------------------------------------------------------------------ generation

    /**
     * Reprojects slot {@code slot} to the target camera into source buffer {@code s}. {@code dcam} = cam_s - cam_t,
     * {@code seconds} from the source frame's content time to the target time.
     */
    static void reproject(int s, int slot, Matrix4f invMs, Matrix4f mt, float[] dcamSeconds, boolean useCompute) {
        State st = State.save();
        try {
            Ctx c = fbos();
            params(invMs, mt, dcamSeconds, null, size());
            if (useCompute && compute) {
                // Clear: depth bits to "nothing landed", colour and depth to hole.
                GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, c.srcFbo[s]);
                GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
                GL11C.glColorMask(true, true, true, true);
                GL11C.glClearColor(0f, 0f, 0f, 0f);
                GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
                try (MemoryStack stack = MemoryStack.stackPush()) {
                    GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, c.srcZFbo[s]);
                    GL30C.glClearBufferuiv(GL11C.GL_COLOR, 0, stack.ints(-1, 0, 0, 0));
                }
                GL42C.glBindImageTexture(0, SRC_Z[s], 0, false, 0, GL15C.GL_READ_WRITE, GL30C.GL_R32UI);
                bindTex(0, DEPTH[slot]);
                bindTex(1, WORLD[slot]);
                bindTex(2, VEL[slot]);
                int gx = (width + 7) / 8;
                int gy = (height + 7) / 8;
                GL20C.glUseProgram(pSplatDepth);
                GL43C.glDispatchCompute(gx, gy, 1);
                GL42C.glMemoryBarrier(GL42C.GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
                GL42C.glBindImageTexture(0, SRC_Z[s], 0, false, 0, GL15C.GL_READ_ONLY, GL30C.GL_R32UI);
                GL42C.glBindImageTexture(1, SRC_COLOR[s], 0, false, 0, GL15C.GL_WRITE_ONLY, GL11C.GL_RGBA8);
                GL42C.glBindImageTexture(2, SRC_DEPTH[s], 0, false, 0, GL15C.GL_WRITE_ONLY, GL30C.GL_R32F);
                GL20C.glUseProgram(pSplatColor);
                GL43C.glDispatchCompute(gx, gy, 1);
                GL42C.glMemoryBarrier(GL42C.GL_TEXTURE_FETCH_BARRIER_BIT | GL42C.GL_FRAMEBUFFER_BARRIER_BIT);
            } else {
                fullscreenState(c.srcFbo[s]);
                GL20C.glUseProgram(pGather);
                bindTex(0, DEPTH[slot]);
                bindTex(1, WORLD[slot]);
                bindTex(2, VEL[slot]);
                GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
            }
        } finally {
            st.restore();
        }
    }

    /**
     * Combines the reprojected sources (weights; a negative weight leaves that source out), fills holes, puts the HUD
     * of {@code hudSlot} on top, into {@code targetFbo} (0 = the window's back buffer). With {@code countHoles}, an
     * occlusion query counts the hole pixels (read a frame later, never waited for).
     */
    static void combine(int targetFbo, float w0, float w1, int hudSlot, boolean vignette, float[] vigColor, int vigTex,
                        boolean countHoles) {
        State st = State.save();
        try {
            fullscreenState(targetFbo);
            GL11C.glColorMask(true, true, true, false);
            float[] weight = {w0, w1, vignette ? 1f : 0f, 0f};
            float[] vig = {vigColor[0], vigColor[1], vigColor[2], 1f};
            paramsVec(size(), weight, vig);
            GL20C.glUseProgram(pCombine);
            bindTex(0, SRC_COLOR[0]);
            bindTex(1, SRC_DEPTH[0]);
            bindTex(2, SRC_COLOR[1]);
            bindTex(3, SRC_DEPTH[1]);
            bindTex(4, FINAL[hudSlot]);
            bindTex(5, WORLD[hudSlot]);
            bindTex(6, vignette ? vigTex : WORLD[hudSlot]);
            GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
            Ctx c = ctx();
            if (countHoles && !c.queryPending) {
                weight[3] = 1f;
                paramsVec(size(), weight, vig);
                GL11C.glColorMask(false, false, false, false);
                GL15C.glBeginQuery(GL15C.GL_SAMPLES_PASSED, c.query);
                GL11C.glDrawArrays(GL11C.GL_TRIANGLES, 0, 3);
                GL15C.glEndQuery(GL15C.GL_SAMPLES_PASSED);
                c.queryPending = true;
            }
        } finally {
            st.restore();
        }
    }

    /** The hole count of the last counted generated frame once the GPU has it, else -1 (never waits). */
    static long holes() {
        Ctx c = ctx();
        if (c.queryPending && GL15C.glGetQueryObjecti(c.query, GL15C.GL_QUERY_RESULT_AVAILABLE) != 0) {
            c.lastHoles = GL15C.glGetQueryObjecti(c.query, GL15C.GL_QUERY_RESULT);
            c.queryPending = false;
            return c.lastHoles;
        }
        return -1;
    }

    /** A stored real frame (as shown, HUD included) into the target (interpolation shows real frames late). */
    static void showFinal(int slot, int targetFbo) {
        State st = State.save();
        try {
            // Framebuffers are per context: attach the slot's image to this context's read framebuffer (attaching it
            // again also makes another context's finished writes visible here).
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, ctx().readFbo);
            GL30C.glFramebufferTexture2D(GL30C.GL_READ_FRAMEBUFFER, GL30C.GL_COLOR_ATTACHMENT0, GL11C.GL_TEXTURE_2D, FINAL[slot], 0);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, targetFbo);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glColorMask(true, true, true, false);
            GL30C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);
        } finally {
            st.restore();
        }
    }

    // ------------------------------------------------------------------ present thread: sync objects and contexts

    /** A fence after everything this context issued so far, flushed so that another context can wait on it. */
    static long fence() {
        long f = GL32C.glFenceSync(GL32C.GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        GL11C.glFlush();
        return f;
    }

    /** Waits up to {@code timeoutNs} on the CPU; true once the fence signaled (or it is gone: never wait forever). */
    static boolean signaled(long fence, long timeoutNs) {
        return GL32C.glClientWaitSync(fence, 0, Math.max(0L, timeoutNs)) != GL32C.GL_TIMEOUT_EXPIRED;
    }

    /** This context's GPU waits for the fence before what comes next; the CPU does not wait. */
    static void gpuWait(long fence) {
        GL32C.glWaitSync(fence, 0, GL32C.GL_TIMEOUT_IGNORED);
    }

    static void deleteFence(long fence) {
        if (fence != 0) {
            GL32C.glDeleteSync(fence);
        }
    }

    static void finish() {
        GL11C.glFinish();
    }

    /** Self-test: a slot's finished frame set to one colour. */
    static void clearFinal(int slot, float r, float g, float b) {
        State st = State.save();
        try {
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, FINAL_FBO[slot]);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glColorMask(true, true, true, true);
            GL11C.glClearColor(r, g, b, 1f);
            GL11C.glClear(GL11C.GL_COLOR_BUFFER_BIT);
        } finally {
            st.restore();
        }
    }

    /** Self-test: one pixel of this context's window back buffer, RGBA8 packed little-endian. */
    static int backPixel(int x, int y) {
        int prev = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, 0);
        int[] px = new int[1];
        GL11C.glReadPixels(x, y, 1, 1, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, px);
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, prev);
        return px[0];
    }

    /** The main target into the window's back buffer, as vanilla's blit does (RGB, 1:1): when the window comes back mid-frame. */
    static void blitToWindow(int mainFbo) {
        State st = State.save();
        try {
            GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, mainFbo);
            GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, 0);
            GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
            GL11C.glColorMask(true, true, true, false);
            GL30C.glBlitFramebuffer(0, 0, width, height, 0, 0, width, height, GL11C.GL_COLOR_BUFFER_BIT, GL11C.GL_NEAREST);
        } finally {
            st.restore();
        }
    }

    /**
     * The present thread's context on X11 (GLX). A second context that shares the game's textures, programs and sync
     * objects is made current on the game's window in the present thread, and the game's own context moves to a hidden
     * 16x16 window of the same pixel format, so the two never draw to the same surface: the game renders into its
     * targets as always, the present thread alone draws to the window and swaps. GLFW creates the hidden window and
     * its shared context; GLX moves the contexts. Vulkan equivalent: the swapchain belongs to a present queue thread,
     * the game submits to the graphics queue.
     */
    static final class Glx {
        static long display;
        static long visible;
        static long mainCtx;
        static long hiddenWindow;
        static long hidden;
        static long presentCtx;
        static boolean swapControl;

        private Glx() {
        }

        /** Render thread. Null when ready, else why the present thread cannot run here. */
        static String open(long window) {
            if (hiddenWindow != 0) {
                return null;
            }
            int platform = GLFW.glfwGetPlatform();
            if (platform != GLFW.GLFW_PLATFORM_X11) {
                return "the present thread needs X11 (GLX); GLFW runs on platform 0x" + Integer.toHexString(platform);
            }
            if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_CONTEXT_CREATION_API) != GLFW.GLFW_NATIVE_CONTEXT_API) {
                return "the game's context is not a GLX context";
            }
            display = GLFWNativeX11.glfwGetX11Display();
            mainCtx = GLFWNativeGLX.glfwGetGLXContext(window);
            visible = GLFWNativeGLX.glfwGetGLXWindow(window);
            long cfg = GLFWNativeGLX.glfwGetGLXFBConfig(window);
            if (display == 0 || mainCtx == 0 || visible == 0 || cfg == 0) {
                return "no GLX handles for the game's window";
            }
            swapControl = GL.createCapabilitiesGLX(display).GLX_EXT_swap_control;
            GLFW.glfwDefaultWindowHints();
            GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_FOCUSED, GLFW.GLFW_FALSE);
            GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_OPENGL_API);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_CREATION_API, GLFW.GLFW_NATIVE_CONTEXT_API);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_CONTEXT_VERSION_MAJOR));
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_CONTEXT_VERSION_MINOR));
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_OPENGL_PROFILE));
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_OPENGL_FORWARD_COMPAT));
            hiddenWindow = GLFW.glfwCreateWindow(16, 16, "Antimatter present", 0L, window);
            GLFW.glfwDefaultWindowHints();
            if (hiddenWindow == 0) {
                return "GLFW could not create a shared context";
            }
            presentCtx = GLFWNativeGLX.glfwGetGLXContext(hiddenWindow);
            hidden = GLFWNativeGLX.glfwGetGLXWindow(hiddenWindow);
            int a = configId(cfg);
            int b = configId(GLFWNativeGLX.glfwGetGLXFBConfig(hiddenWindow));
            if (presentCtx == 0 || hidden == 0 || a != b) {
                close();
                return "the shared context got another pixel format (" + a + " vs " + b + ")";
            }
            return null;
        }

        private static int configId(long cfg) {
            int[] v = new int[1];
            GLX13.glXGetFBConfigAttrib(display, cfg, GLX13.GLX_FBCONFIG_ID, v);
            return v[0];
        }

        /** Render thread: the game's context onto the hidden window (it never draws to the game's window then). */
        static boolean renderToHidden() {
            return GLX13.glXMakeContextCurrent(display, hidden, hidden, mainCtx);
        }

        /** Render thread: the game's context back onto the game's window. */
        static boolean renderToWindow() {
            return GLX13.glXMakeContextCurrent(display, visible, visible, mainCtx);
        }

        /** Present thread. */
        static boolean presentToWindow() {
            return GLX13.glXMakeContextCurrent(display, visible, visible, presentCtx);
        }

        /** Present thread, before it ends. */
        static void presentRelease() {
            GLX13.glXMakeContextCurrent(display, 0L, 0L, 0L);
        }

        static void swap() {
            GLX.glXSwapBuffers(display, visible);
        }

        static void interval(int i) {
            if (swapControl) {
                GLXEXTSwapControl.glXSwapIntervalEXT(display, visible, i);
            }
        }

        /** Render thread, with the present thread gone. */
        static void close() {
            if (hiddenWindow != 0) {
                GLFW.glfwDestroyWindow(hiddenWindow);
                hiddenWindow = 0;
                hidden = 0;
                presentCtx = 0;
            }
        }
    }

    /** RGBA of a framebuffer (0 = window back buffer). */
    static ByteBuffer read(int fbo, ByteBuffer out) {
        int prev = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, fbo);
        GL11C.glReadPixels(0, 0, width, height, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, out);
        GL30C.glBindFramebuffer(GL30C.GL_READ_FRAMEBUFFER, prev);
        return out;
    }

    /** Self-test: fills a slot with a known frame (colour pattern, constant depth, no entity motion, T = 1). */
    static void testFill(int slot, ByteBuffer rgba, float depth) {
        State st = State.save();
        try {
            ByteBuffer d = MemoryUtil.memAlloc(width * height * 4);
            ByteBuffer z = MemoryUtil.memCalloc(width * height * 8);
            try {
                for (int i = 0; i < width * height; i++) {
                    d.putFloat(i * 4, depth);
                }
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0);
                GL11C.glPixelStorei(GL11C.GL_UNPACK_ALIGNMENT, 4);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, WORLD[slot]);
                GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, width, height, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, rgba);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, FINAL[slot]);
                GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, width, height, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, rgba);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, DEPTH[slot]);
                GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, width, height, GL11C.GL_RED, GL11C.GL_FLOAT, d);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, VEL[slot]);
                GL11C.glTexSubImage2D(GL11C.GL_TEXTURE_2D, 0, 0, 0, width, height, GL11C.GL_RGBA, GL30C.GL_HALF_FLOAT, z);
            } finally {
                MemoryUtil.memFree(d);
                MemoryUtil.memFree(z);
            }
        } finally {
            st.restore();
        }
    }

    /** Self-test target: a colour framebuffer of the backend's size. Returns {fbo, texture}. */
    static int[] testTarget() {
        int prev = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
        int prevTex = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        int t = tex(GL11C.GL_RGBA8, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, false);
        int f = fbo(t, 0);
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, prev);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, prevTex);
        return new int[]{f, t};
    }

    static void freeTarget(int[] ft) {
        GL30C.glDeleteFramebuffers(ft[0]);
        GL11C.glDeleteTextures(ft[1]);
    }

    static int glErrors() {
        int n = 0;
        while (GL11C.glGetError() != GL11C.GL_NO_ERROR) {
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------------ helpers

    private static float[] size() {
        return new float[]{width, height, 0, 0};
    }

    private static void fullscreenState(int fbo) {
        GL30C.glBindFramebuffer(GL30C.GL_DRAW_FRAMEBUFFER, fbo);
        GL11C.glViewport(0, 0, width, height);
        GL11C.glDisable(GL11C.GL_SCISSOR_TEST);
        GL11C.glDisable(GL11C.GL_DEPTH_TEST);
        GL11C.glDisable(GL11C.GL_BLEND);
        GL11C.glDisable(GL11C.GL_CULL_FACE);
        GL11C.glDisable(GL11C.GL_STENCIL_TEST);
        GL11C.glDisable(GL30C.GL_FRAMEBUFFER_SRGB);
        GL11C.glColorMask(true, true, true, true);
        GL30C.glBindVertexArray(ctx().vao);
    }

    private static void bindTex(int unit, int tex) {
        GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + unit);
        GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex);
        GL33C.glBindSampler(unit, 0);
    }

    /** std140 block: two mat4 then up to two vec4 (layout of reproject, entity and motion). */
    private static void params(Matrix4f a, Matrix4f b, float[] v0, float[] v1, float[] size) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buf = stack.calloc(256);
            a.get(0, buf);
            b.get(64, buf);
            int off = 128;
            if (v0 != null) {
                for (int i = 0; i < 4; i++) {
                    buf.putFloat(off + i * 4, v0[i]);
                }
                off += 16;
            }
            for (int i = 0; i < 4; i++) {
                buf.putFloat(off + i * 4, size[i]);
            }
            upload(buf, 256);
        }
    }

    /** std140 block of vec4 only (combine). */
    private static void paramsVec(float[]... vs) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            ByteBuffer buf = stack.calloc(16 * vs.length);
            for (int k = 0; k < vs.length; k++) {
                for (int i = 0; i < 4; i++) {
                    buf.putFloat(k * 16 + i * 4, vs[k][i]);
                }
            }
            upload(buf, 16 * vs.length);
        }
    }

    private static void upload(ByteBuffer buf, int bytes) {
        int prev = GL11C.glGetInteger(GL31C.GL_UNIFORM_BUFFER_BINDING);
        int ubo = ctx().ubo;
        GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, ubo);
        GL15C.glBufferSubData(GL31C.GL_UNIFORM_BUFFER, 0, MemoryUtil.memSlice(buf, 0, bytes));
        GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, prev);
        GL30C.glBindBufferBase(GL31C.GL_UNIFORM_BUFFER, UBO_BINDING, ubo);
    }

    /** Every piece of GL state the passes change, read from GL and put back exactly. */
    static final class State {
        private static final int UNITS = 7;
        private static final int IMAGES = 3;
        final int[] vp = new int[4];
        final int[] mask = new int[4];
        final int[] tex = new int[UNITS];
        final int[] sampler = new int[UNITS];
        final int[] image = new int[IMAGES];
        final int[] imageAccess = new int[IMAGES];
        final int[] imageFormat = new int[IMAGES];
        final float[] clear = new float[4];
        int draw;
        int read;
        int program;
        int vaoB;
        int active;
        int arrayBuf;
        int uniformBuf;
        int uboIndexed;
        boolean scissor;
        boolean depth;
        boolean blend;
        boolean cull;
        boolean stencil;
        boolean srgb;

        static State save() {
            State s = new State();
            s.draw = GL11C.glGetInteger(GL30C.GL_DRAW_FRAMEBUFFER_BINDING);
            s.read = GL11C.glGetInteger(GL30C.GL_READ_FRAMEBUFFER_BINDING);
            GL11C.glGetIntegerv(GL11C.GL_VIEWPORT, s.vp);
            GL11C.glGetIntegerv(GL11C.GL_COLOR_WRITEMASK, s.mask);
            GL11C.glGetFloatv(GL11C.GL_COLOR_CLEAR_VALUE, s.clear);
            s.scissor = GL11C.glIsEnabled(GL11C.GL_SCISSOR_TEST);
            s.depth = GL11C.glIsEnabled(GL11C.GL_DEPTH_TEST);
            s.blend = GL11C.glIsEnabled(GL11C.GL_BLEND);
            s.cull = GL11C.glIsEnabled(GL11C.GL_CULL_FACE);
            s.stencil = GL11C.glIsEnabled(GL11C.GL_STENCIL_TEST);
            s.srgb = GL11C.glIsEnabled(GL30C.GL_FRAMEBUFFER_SRGB);
            s.program = GL11C.glGetInteger(GL20C.GL_CURRENT_PROGRAM);
            s.vaoB = GL11C.glGetInteger(GL30C.GL_VERTEX_ARRAY_BINDING);
            s.arrayBuf = GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
            s.uniformBuf = GL11C.glGetInteger(GL31C.GL_UNIFORM_BUFFER_BINDING);
            s.uboIndexed = GL30C.glGetIntegeri(GL31C.GL_UNIFORM_BUFFER_BINDING, UBO_BINDING);
            s.active = GL11C.glGetInteger(GL13C.GL_ACTIVE_TEXTURE);
            for (int i = 0; i < UNITS; i++) {
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + i);
                s.tex[i] = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
                s.sampler[i] = GL11C.glGetInteger(GL33C.GL_SAMPLER_BINDING);
            }
            GL13C.glActiveTexture(s.active);
            if (compute) {
                for (int i = 0; i < IMAGES; i++) {
                    s.image[i] = GL30C.glGetIntegeri(GL42C.GL_IMAGE_BINDING_NAME, i);
                    s.imageAccess[i] = GL30C.glGetIntegeri(GL42C.GL_IMAGE_BINDING_ACCESS, i);
                    s.imageFormat[i] = GL30C.glGetIntegeri(GL42C.GL_IMAGE_BINDING_FORMAT, i);
                }
            }
            return s;
        }

        void restore() {
            if (compute) {
                for (int i = 0; i < IMAGES; i++) {
                    GL42C.glBindImageTexture(i, image[i], 0, false, 0, imageAccess[i] == 0 ? GL15C.GL_READ_ONLY : imageAccess[i],
                            imageFormat[i] == 0 ? GL30C.GL_R32UI : imageFormat[i]);
                }
            }
            for (int i = 0; i < UNITS; i++) {
                GL13C.glActiveTexture(GL13C.GL_TEXTURE0 + i);
                GL11C.glBindTexture(GL11C.GL_TEXTURE_2D, tex[i]);
                GL33C.glBindSampler(i, sampler[i]);
            }
            GL13C.glActiveTexture(active);
            GL30C.glBindBufferBase(GL31C.GL_UNIFORM_BUFFER, UBO_BINDING, uboIndexed);
            GL15C.glBindBuffer(GL31C.GL_UNIFORM_BUFFER, uniformBuf);
            GL15C.glBindBuffer(GL15C.GL_ARRAY_BUFFER, arrayBuf);
            GL30C.glBindVertexArray(vaoB);
            GL20C.glUseProgram(program);
            GL11C.glClearColor(clear[0], clear[1], clear[2], clear[3]);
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
