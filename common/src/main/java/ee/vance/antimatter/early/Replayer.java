package ee.vance.antimatter.early;

import org.joml.Matrix4f;
import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL32C.*;

/**
 * Plays a recorded {@link Scene} back with plain GL 3.2: the same programs (compiled from the recorded sources with the
 * recorded attribute locations), uniforms, textures, state and vertex bytes, into an offscreen target the size of the
 * window. Only the panorama's model view matrix and the splash text's glyph positions are recomputed per frame, with
 * the game's own formulas ({@link Poses}), and NeoForge's blinking update mark follows the wall clock. Then the queued-click
 * mark (and a pack loading screen's own bar) are drawn on top.
 */
public final class Replayer {
    public static final class Params {
        public int frame;
        public float yaw;
        public long millis;
        public int splash = -1;
        public float bar = -1f;
        public int queued = -1;
        public long nanos = System.nanoTime();
        /** The wall clock the game's own blinking marks use (System.currentTimeMillis). */
        public long wallMillis = System.currentTimeMillis();
        /** The cursor in GUI pixels (dynamic ops follow it), or -1 when it is not over the window. */
        /** The cursor in GUI pixels (negative outside the window, like the game's), NaN when unknown. */
        public float mouseX = Float.NaN, mouseY = Float.NaN;
    }

    private static final class Obj {
        int vao;
        int[] vbos;
        int ebo;
        int posBuffer = -1;
        int posOffset, posStride;
        ByteBuffer posBytes;
        float[] posed;
    }

    private final Scene s;
    private int[] programs;
    private final List<Map<String, Integer>> uniformLocs = new ArrayList<>();
    private int[] textures;
    private final Map<Scene.Op, Obj> objs = new IdentityHashMap<>();
    private int fbo, color, depth;
    private int[] targets = new int[0];
    private int[] renderbuffers = new int[0];
    private int barProgram, barVao, barVbo, barColor;
    private final float[] panoMatrix = new float[16];
    private long animStart = -1;

    public Replayer(Scene scene) {
        this.s = scene;
    }

    public Scene scene() {
        return s;
    }

    // ---------------------------------------------------------------- setup

    /** Creates every GL object. The context must be current. Throws when anything fails (caller falls back). */
    public void init() {
        programs = new int[s.programs.size()];
        for (int i = 0; i < programs.length; i++) {
            programs[i] = link(s.programs.get(i));
            uniformLocs.add(new HashMap<>());
        }
        int[] unpack = {glGetInteger(GL_UNPACK_ALIGNMENT), glGetInteger(GL_UNPACK_ROW_LENGTH), glGetInteger(GL_UNPACK_SKIP_ROWS),
                glGetInteger(GL_UNPACK_SKIP_PIXELS), glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING)};
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int prevTex = glGetInteger(GL_TEXTURE_BINDING_2D);
        int prevVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int prevArray = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
        glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        glPixelStorei(GL_UNPACK_SKIP_ROWS, 0);
        glPixelStorei(GL_UNPACK_SKIP_PIXELS, 0);
        glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
        try {
            framebuffer();
            textures = new int[s.textures.size()];
            for (int i = 0; i < textures.length; i++) {
                Scene.Texture t = s.textures.get(i);
                if (i == s.mainColorTex || i == s.mainDepthTex) {
                    // The frame's own attachments are the replay target's.
                    textures[i] = i == s.mainColorTex ? color : depth;
                    continue;
                }
                int id = glGenTextures();
                textures[i] = id;
                glBindTexture(GL_TEXTURE_2D, id);
                if (t.renderTarget) {
                    boolean d = Uniforms.depthFormat(t.internalFormat);
                    glTexImage2D(GL_TEXTURE_2D, 0, t.internalFormat, t.w, t.h, 0, d ? GL_DEPTH_COMPONENT : GL_RGBA,
                            d ? GL_FLOAT : GL_UNSIGNED_BYTE, (ByteBuffer) null);
                    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, 0);
                    continue;
                }
                boolean depthTex = Uniforms.depthFormat(t.internalFormat);
                for (int l = 0; l < t.levels.length; l++) {
                    ByteBuffer bb = MemoryUtil.memAlloc(t.levels[l].length);
                    try {
                        bb.put(t.levels[l]).flip();
                        glTexImage2D(GL_TEXTURE_2D, l, t.internalFormat, t.lw[l], t.lh[l], 0, depthTex ? GL_DEPTH_COMPONENT : GL_RGBA,
                                depthTex ? GL_FLOAT : GL_UNSIGNED_BYTE, bb);
                    } finally {
                        MemoryUtil.memFree(bb);
                    }
                }
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_BASE_LEVEL, 0);
                glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL, Math.max(0, t.levels.length - 1));
            }
            for (List<Scene.Op> f : s.frames) {
                for (Scene.Op o : f) {
                    build(o);
                }
            }
            for (Scene.Splash sp : s.splashes) {
                for (Scene.Op o : sp.ops) {
                    build(o);
                }
            }
            offscreen();
            bar();
        } finally {
            glBindTexture(GL_TEXTURE_2D, prevTex);
            glActiveTexture(active);
            glBindVertexArray(prevVao);
            glBindBuffer(GL_ARRAY_BUFFER, prevArray);
            glPixelStorei(GL_UNPACK_ALIGNMENT, unpack[0]);
            glPixelStorei(GL_UNPACK_ROW_LENGTH, unpack[1]);
            glPixelStorei(GL_UNPACK_SKIP_ROWS, unpack[2]);
            glPixelStorei(GL_UNPACK_SKIP_PIXELS, unpack[3]);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack[4]);
        }
        int err = glGetError();
        if (err != GL_NO_ERROR) {
            throw new IllegalStateException("GL error 0x" + Integer.toHexString(err) + " while preparing the scene");
        }
    }

    private static int link(Scene.Program p) {
        int prog = glCreateProgram();
        int[] shaders = new int[p.sources.length];
        for (int i = 0; i < shaders.length; i++) {
            int sh = glCreateShader(p.shaderTypes[i]);
            glShaderSource(sh, p.sources[i]);
            glCompileShader(sh);
            if (glGetShaderi(sh, GL_COMPILE_STATUS) == GL_FALSE) {
                String log = glGetShaderInfoLog(sh);
                throw new IllegalStateException("shader compile: " + log);
            }
            glAttachShader(prog, sh);
            shaders[i] = sh;
        }
        for (int i = 0; i < p.attribNames.length; i++) {
            if (p.attribLocs[i] >= 0) {
                glBindAttribLocation(prog, p.attribLocs[i], p.attribNames[i]);
            }
        }
        glLinkProgram(prog);
        for (int sh : shaders) {
            glDetachShader(prog, sh);
            glDeleteShader(sh);
        }
        if (glGetProgrami(prog, GL_LINK_STATUS) == GL_FALSE) {
            throw new IllegalStateException("program link: " + glGetProgramInfoLog(prog));
        }
        for (int i = 0; i < p.attribNames.length; i++) {
            if (p.attribLocs[i] >= 0 && glGetAttribLocation(prog, p.attribNames[i]) != p.attribLocs[i]) {
                throw new IllegalStateException("attribute " + p.attribNames[i] + " moved");
            }
        }
        return prog;
    }

    private void build(Scene.Op o) {
        if (o.type != Scene.OP_DRAW || objs.containsKey(o)) {
            return;
        }
        Obj b = new Obj();
        b.vao = glGenVertexArrays();
        glBindVertexArray(b.vao);
        b.vbos = new int[o.buffers.length];
        for (int i = 0; i < o.buffers.length; i++) {
            b.vbos[i] = glGenBuffers();
            glBindBuffer(GL_ARRAY_BUFFER, b.vbos[i]);
            ByteBuffer bb = MemoryUtil.memAlloc(Math.max(1, o.buffers[i].length));
            try {
                bb.put(o.buffers[i]).flip();
                glBufferData(GL_ARRAY_BUFFER, bb, o.local != null || o.dynamic != null ? GL_DYNAMIC_DRAW : GL_STATIC_DRAW);
            } finally {
                MemoryUtil.memFree(bb);
            }
        }
        for (Scene.Attrib a : o.attribs) {
            glBindBuffer(GL_ARRAY_BUFFER, b.vbos[a.buffer]);
            if (a.integer) {
                glVertexAttribIPointer(a.index, a.size, a.type, a.stride, a.offset);
            } else {
                glVertexAttribPointer(a.index, a.size, a.type, a.normalized, a.stride, a.offset);
            }
            glEnableVertexAttribArray(a.index);
        }
        b.ebo = glGenBuffers();
        glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, b.ebo);
        ByteBuffer ib = MemoryUtil.memAlloc(Math.max(1, o.indices.length));
        try {
            ib.put(o.indices).flip();
            glBufferData(GL_ELEMENT_ARRAY_BUFFER, ib, GL_STATIC_DRAW);
        } finally {
            MemoryUtil.memFree(ib);
        }
        glBindVertexArray(0);
        if (o.dynamic != null) {
            b.posBuffer = 0;
            b.posBytes = BufferUtils.createByteBuffer(o.buffers[0].length).order(ByteOrder.nativeOrder());
            b.posBytes.put(o.buffers[0]).flip();
        }
        if (o.local != null && o.posAttrib >= 0) {
            Scene.Attrib a = o.attribs[o.posAttrib];
            b.posBuffer = a.buffer;
            b.posOffset = (int) a.offset;
            b.posStride = a.stride;
            b.posBytes = BufferUtils.createByteBuffer(o.buffers[a.buffer].length).order(ByteOrder.nativeOrder());
            b.posBytes.put(o.buffers[a.buffer]).flip();
            b.posed = new float[o.local.length];
        }
        objs.put(o, b);
    }

    private void framebuffer() {
        int prevFb = glGetInteger(GL_FRAMEBUFFER_BINDING);
        color = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, color);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, s.fbW, s.fbH, 0, GL_RGBA, GL_UNSIGNED_BYTE, (ByteBuffer) null);
        // Same depth attachment as the game's main render target.
        depth = glGenTextures();
        glBindTexture(GL_TEXTURE_2D, depth);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_COMPARE_MODE, GL_NONE);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT, s.fbW, s.fbH, 0, GL_DEPTH_COMPONENT, GL_FLOAT, (ByteBuffer) null);
        fbo = glGenFramebuffers();
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, color, 0);
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, depth, 0);
        int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
        glBindFramebuffer(GL_FRAMEBUFFER, prevFb);
        if (status != GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("framebuffer incomplete 0x" + Integer.toHexString(status));
        }
    }

    /** The screen's own offscreen framebuffers (post effects), attached to their render target textures. */
    private void offscreen() {
        int prevFb = glGetInteger(GL_FRAMEBUFFER_BINDING);
        int prevRb = glGetInteger(GL_RENDERBUFFER_BINDING);
        targets = new int[s.fbos.size() + 1];
        renderbuffers = new int[s.fbos.size() + 1];
        targets[0] = fbo;
        for (int i = 0; i < s.fbos.size(); i++) {
            Scene.Fbo f = s.fbos.get(i);
            int id = glGenFramebuffers();
            targets[i + 1] = id;
            glBindFramebuffer(GL_FRAMEBUFFER, id);
            if (f.color >= 0) {
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, textures[f.color], 0);
            }
            if (f.depth >= 0) {
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_TEXTURE_2D, textures[f.depth], 0);
            } else if (f.depthRenderbuffer != 0) {
                int rb = glGenRenderbuffers();
                renderbuffers[i + 1] = rb;
                glBindRenderbuffer(GL_RENDERBUFFER, rb);
                glRenderbufferStorage(GL_RENDERBUFFER, f.depthRenderbuffer, f.w, f.h);
                glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, rb);
            }
            int status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
            if (status != GL_FRAMEBUFFER_COMPLETE) {
                glBindFramebuffer(GL_FRAMEBUFFER, prevFb);
                glBindRenderbuffer(GL_RENDERBUFFER, prevRb);
                throw new IllegalStateException("offscreen framebuffer incomplete 0x" + Integer.toHexString(status));
            }
        }
        glBindFramebuffer(GL_FRAMEBUFFER, prevFb);
        glBindRenderbuffer(GL_RENDERBUFFER, prevRb);
    }

    private void bar() {
        String vs = "#version 150\nin vec2 Position;\nvoid main() { gl_Position = vec4(Position, 0.0, 1.0); }\n";
        String fs = "#version 150\nuniform vec4 Color;\nout vec4 fragColor;\nvoid main() { fragColor = Color; }\n";
        Scene.Program p = new Scene.Program();
        p.shaderTypes = new int[]{GL_VERTEX_SHADER, GL_FRAGMENT_SHADER};
        p.sources = new String[]{vs, fs};
        p.attribNames = new String[]{"Position"};
        p.attribLocs = new int[]{0};
        barProgram = link(p);
        barColor = glGetUniformLocation(barProgram, "Color");
        barVao = glGenVertexArrays();
        glBindVertexArray(barVao);
        barVbo = glGenBuffers();
        glBindBuffer(GL_ARRAY_BUFFER, barVbo);
        glBufferData(GL_ARRAY_BUFFER, 4L * 2 * 6, GL_DYNAMIC_DRAW);
        glVertexAttribPointer(0, 2, GL_FLOAT, false, 8, 0);
        glEnableVertexAttribArray(0);
        glBindVertexArray(0);
    }

    // ---------------------------------------------------------------- drawing

    /** Draws one frame into the offscreen target and leaves it bound. */
    public void render(Params p) {
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        List<Scene.Op> frame = s.frames.get(Math.max(0, Math.min(p.frame, s.frames.size() - 1)));
        boolean splashDone = false;
        int blink = Scene.blinkPhase(p.wallMillis);
        for (Scene.Op o : frame) {
            if (o.tag == Scene.TAG_BLINK && o.panoPass != blink) {
                continue;
            }
            if (o.tag == Scene.TAG_SPLASH) {
                if (!splashDone && p.splash >= 0 && p.splash < s.splashes.size()) {
                    for (Scene.Op so : s.splashes.get(p.splash).ops) {
                        exec(so, p, s.splashes.get(p.splash));
                    }
                }
                splashDone = true;
                continue;
            }
            exec(o, p, null);
        }
        glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        overlay(p);
        glBindVertexArray(0);
        glUseProgram(0);
    }

    private void exec(Scene.Op o, Params p, Scene.Splash splash) {
        if (o.type != Scene.OP_BLIT) {
            glBindFramebuffer(GL_FRAMEBUFFER, targets[o.target]);
        }
        glViewport(o.viewport[0], o.viewport[1], o.viewport[2], o.viewport[3]);
        if (o.scissor) {
            glEnable(GL_SCISSOR_TEST);
        } else {
            glDisable(GL_SCISSOR_TEST);
        }
        glScissor(o.scissorBox[0], o.scissorBox[1], o.scissorBox[2], o.scissorBox[3]);
        glColorMask(o.colorMask[0], o.colorMask[1], o.colorMask[2], o.colorMask[3]);
        glDepthMask(o.depthMask);
        if (o.type == Scene.OP_BLIT) {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, targets[o.blitSource]);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, targets[o.target]);
            glBlitFramebuffer(o.blitSrc[0], o.blitSrc[1], o.blitSrc[2], o.blitSrc[3], o.blitDst[0], o.blitDst[1], o.blitDst[2], o.blitDst[3],
                    o.blitMask, o.blitFilter);
            glBindFramebuffer(GL_FRAMEBUFFER, fbo);
            return;
        }
        if (o.type == Scene.OP_CLEAR) {
            glClearColor(o.clearColor[0], o.clearColor[1], o.clearColor[2], o.clearColor[3]);
            glClearDepth(o.clearDepth);
            glClear(o.clearMask);
            return;
        }
        toggle(GL_BLEND, o.blend);
        glBlendFuncSeparate(o.srcRGB, o.dstRGB, o.srcA, o.dstA);
        glBlendEquationSeparate(o.eqRGB, o.eqA);
        toggle(GL_DEPTH_TEST, o.depthTest);
        glDepthFunc(o.depthFunc);
        toggle(GL_CULL_FACE, o.cull);
        glCullFace(o.cullMode);
        glFrontFace(o.frontFace);
        toggle(GL_COLOR_LOGIC_OP, o.logicOp);
        glLogicOp(o.logicOpMode);
        toggle(GL_POLYGON_OFFSET_FILL, o.polyFill);
        glPolygonOffset(o.polyFactor, o.polyUnits);
        int prog = programs[o.program];
        glUseProgram(prog);
        Map<String, Integer> locs = uniformLocs.get(o.program);
        for (Scene.Uniform u : o.uniforms) {
            int loc = locs.computeIfAbsent(u.name, n -> glGetUniformLocation(prog, n));
            if (o.tag == Scene.TAG_PANORAMA && u.name.equals("ModelViewMat") && u.f != null && u.f.length == 16) {
                Poses.panorama(o.panoPass, s.pitch, p.yaw).get(panoMatrix);
                Uniforms.upload(loc, u.type, panoMatrix, null);
            } else {
                Uniforms.upload(loc, u.type, u.f, u.i);
            }
        }
        for (Scene.Tex t : o.tex) {
            glActiveTexture(GL_TEXTURE0 + t.unit);
            if (t.texture < 0) {
                glBindTexture(GL_TEXTURE_2D, 0);
                continue;
            }
            int ti = t.texture;
            if (o.animTex != null && t.unit == 0) {
                // An animated image: the frame for this moment (the clock starts with the first frame drawn).
                if (animStart < 0) {
                    animStart = p.millis;
                }
                long at = Math.floorMod(p.millis - animStart, (long) o.animEnd[o.animEnd.length - 1]);
                int f = 0;
                while (f < o.animEnd.length - 1 && at >= o.animEnd[f]) {
                    f++;
                }
                ti = o.animTex[f];
            }
            glBindTexture(GL_TEXTURE_2D, textures[ti]);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, t.minFilter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, t.magFilter);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, t.wrapS);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, t.wrapT);
        }
        glActiveTexture(GL_TEXTURE0);
        Obj b = objs.get(o);
        glBindVertexArray(b.vao);
        if (b.posBuffer >= 0 && splash != null) {
            Matrix4f pose = Poses.splash(s.splashBase, s.splashScreenW, splash.fontWidth, p.millis);
            Poses.poseGlyphs(pose, o.local, b.posed);
            int n = o.local.length / 3;
            for (int v = 0; v < n; v++) {
                int at = b.posOffset + v * b.posStride;
                b.posBytes.putFloat(at, b.posed[v * 3]);
                b.posBytes.putFloat(at + 4, b.posed[v * 3 + 1]);
                b.posBytes.putFloat(at + 8, b.posed[v * 3 + 2]);
            }
            glBindBuffer(GL_ARRAY_BUFFER, b.vbos[b.posBuffer]);
            glBufferSubData(GL_ARRAY_BUFFER, 0, b.posBytes);
        }
        if (o.dynamic != null) {
            o.dynamic.fill(p.mouseX, p.mouseY, p.millis, b.posBytes);
            b.posBytes.rewind();
            glBindBuffer(GL_ARRAY_BUFFER, b.vbos[0]);
            glBufferSubData(GL_ARRAY_BUFFER, 0, b.posBytes);
        }
        glDrawElements(o.mode, o.count, o.indexType, 0L);
    }

    private static void toggle(int cap, boolean on) {
        if (on) {
            glEnable(cap);
        } else {
            glDisable(cap);
        }
    }

    private void overlay(Params p) {
        if ((p.bar < 0 || s.loadBar == null) && p.queued < 0) {
            return;
        }
        double scale = s.guiScale > 0 ? s.guiScale : 1;
        glViewport(0, 0, s.fbW, s.fbH);
        glDisable(GL_SCISSOR_TEST);
        glDisable(GL_DEPTH_TEST);
        glDisable(GL_CULL_FACE);
        glDisable(GL_COLOR_LOGIC_OP);
        glDisable(GL_POLYGON_OFFSET_FILL);
        glColorMask(true, true, true, true);
        glEnable(GL_BLEND);
        glBlendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
        glBlendEquation(GL_FUNC_ADD);
        glUseProgram(barProgram);
        glBindVertexArray(barVao);
        glBindBuffer(GL_ARRAY_BUFFER, barVbo);
        if (p.queued >= 0 && p.queued < s.widgets.size()) {
            Scene.Widget w = s.widgets.get(p.queued);
            // A short white segment sweeping along the inside bottom edge of the button: the click is queued.
            double phase = ((p.nanos / 1_000_000L) % 900L) / 900.0;
            int inner = Math.max(4, w.w - 4);
            int seg = Math.max(2, inner / 3);
            int x0 = w.x + 2 + (int) Math.round((inner + seg) * phase) - seg;
            int x1 = Math.min(w.x + 2 + inner, x0 + seg);
            x0 = Math.max(w.x + 2, x0);
            if (x1 > x0) {
                double h = halfBand(scale);
                rect(x0, w.y + w.h - 3 + (1 - h) / 2, x1 - x0, h, scale, 1f, 1f, 1f, 0.9f);
            }
        }
        if (p.bar >= 0 && s.loadBar != null) {
            // A pack's loading screen: vanilla's progress bar (LoadingOverlay.drawProgressBar) where its layout puts it.
            int x0 = s.loadBar[0], y0 = s.loadBar[1], x1 = s.loadBar[2], y1 = s.loadBar[3];
            int c = s.loadBarColor;
            float r = ((c >> 16) & 0xFF) / 255f, g = ((c >> 8) & 0xFF) / 255f, b = (c & 0xFF) / 255f, a = ((c >>> 24) & 0xFF) / 255f;
            int filled = (int) Math.ceil((x1 - x0 - 2) * Math.min(1f, p.bar));
            if (filled > 2) {
                rect(x0 + 2, y0 + 2, filled - 2, y1 - y0 - 4, scale, r, g, b, a);
            }
            rect(x0 + 1, y0, x1 - x0 - 2, 1, scale, r, g, b, a);
            rect(x0 + 1, y1 - 1, x1 - x0 - 2, 1, scale, r, g, b, a);
            rect(x0, y0, 1, y1 - y0, scale, r, g, b, a);
            rect(x1 - 1, y0, 1, y1 - y0, scale, r, g, b, a);
        }
        // No bar along the bottom of a title (Vance): the screens that wait for the game say so themselves.
    }

    /** Half of a one-GUI-pixel bar (Vance: loading bars half as thick), never under one window pixel. Same as LoadBar.band. */
    private static double halfBand(double scale) {
        return Math.max(1, Math.round(scale / 2.0)) / scale;
    }

    /** Fills a rectangle given in GUI pixels (top-left origin). */
    private void rect(int gx, double gy, int gw, double gh, double scale, float r, float g, float b, float a) {
        // GUI pixels may be fractional window pixels (a layout can force its own GUI scale).
        float x0 = (float) (gx * scale / s.fbW * 2 - 1);
        float x1 = (float) ((gx + gw) * scale / s.fbW * 2 - 1);
        float y1 = (float) (1 - gy * scale / s.fbH * 2);
        float y0 = (float) (1 - (gy + gh) * scale / s.fbH * 2);
        try (MemoryStack st = MemoryStack.stackPush()) {
            FloatBuffer v = st.floats(x0, y0, x1, y0, x1, y1, x0, y0, x1, y1, x0, y1);
            glBufferSubData(GL_ARRAY_BUFFER, 0, v);
        }
        glUniform4f(barColor, r, g, b, a);
        glDrawArrays(GL_TRIANGLES, 0, 6);
    }

    /** Copies the offscreen image to another framebuffer (0 = the window) of this size. */
    public void blitTo(int target, int w, int h) {
        glDisable(GL_SCISSOR_TEST);
        glColorMask(true, true, true, true);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, fbo);
        glBindFramebuffer(GL_DRAW_FRAMEBUFFER, target);
        glBlitFramebuffer(0, 0, s.fbW, s.fbH, 0, 0, w, h, GL_COLOR_BUFFER_BIT, w == s.fbW && h == s.fbH ? GL_NEAREST : GL_LINEAR);
    }

    public int framebuffer0() {
        return fbo;
    }

    /** RGBA pixels of a framebuffer (rows bottom-up). */
    public static ByteBuffer readPixels(int framebuffer, int w, int h) {
        int prevRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        int[] pack = {glGetInteger(GL_PACK_ALIGNMENT), glGetInteger(GL_PACK_ROW_LENGTH), glGetInteger(GL_PACK_SKIP_ROWS),
                glGetInteger(GL_PACK_SKIP_PIXELS), glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING)};
        glPixelStorei(GL_PACK_ALIGNMENT, 4);
        glPixelStorei(GL_PACK_ROW_LENGTH, 0);
        glPixelStorei(GL_PACK_SKIP_ROWS, 0);
        glPixelStorei(GL_PACK_SKIP_PIXELS, 0);
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, framebuffer);
        ByteBuffer bb = BufferUtils.createByteBuffer(w * h * 4);
        glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, bb);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, prevRead);
        glPixelStorei(GL_PACK_ALIGNMENT, pack[0]);
        glPixelStorei(GL_PACK_ROW_LENGTH, pack[1]);
        glPixelStorei(GL_PACK_SKIP_ROWS, pack[2]);
        glPixelStorei(GL_PACK_SKIP_PIXELS, pack[3]);
        glBindBuffer(GL_PIXEL_PACK_BUFFER, pack[4]);
        return bb;
    }

    /**
     * Compares RGB of two images, ignoring the bottom {@code skipRows} rows (the loading bar). Returns the number of
     * differing pixels; {@code box} gets x0, y0, x1, y1 of the differences (top-left origin) when given.
     */
    public static int compare(ByteBuffer a, ByteBuffer b, int w, int h, int skipRows, int[] box) {
        int diff = 0;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
        for (int y = skipRows; y < h; y++) {
            int row = y * w * 4;
            if (a.slice(row, w * 4).equals(b.slice(row, w * 4))) {
                continue;
            }
            for (int x = 0; x < w; x++) {
                int i = row + x * 4;
                if (a.get(i) != b.get(i) || a.get(i + 1) != b.get(i + 1) || a.get(i + 2) != b.get(i + 2)) {
                    diff++;
                    int ty = h - 1 - y;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, ty);
                    maxY = Math.max(maxY, ty);
                }
            }
        }
        if (box != null && diff > 0) {
            box[0] = minX;
            box[1] = minY;
            box[2] = maxX;
            box[3] = maxY;
        }
        return diff;
    }

    public void delete() {
        for (Obj b : objs.values()) {
            glDeleteVertexArrays(b.vao);
            for (int v : b.vbos) {
                glDeleteBuffers(v);
            }
            glDeleteBuffers(b.ebo);
        }
        objs.clear();
        if (programs != null) {
            for (int p : programs) {
                glDeleteProgram(p);
            }
        }
        if (textures != null) {
            for (int i = 0; i < textures.length; i++) {
                if (i != s.mainColorTex && i != s.mainDepthTex && textures[i] != 0) {
                    glDeleteTextures(textures[i]);
                }
            }
        }
        for (int i = 1; i < targets.length; i++) {
            glDeleteFramebuffers(targets[i]);
            if (renderbuffers[i] != 0) {
                glDeleteRenderbuffers(renderbuffers[i]);
            }
        }
        targets = new int[0];
        if (fbo != 0) {
            glDeleteFramebuffers(fbo);
            glDeleteTextures(color);
            glDeleteTextures(depth);
        }
        if (barProgram != 0) {
            glDeleteProgram(barProgram);
            glDeleteVertexArrays(barVao);
            glDeleteBuffers(barVbo);
        }
        fbo = 0;
        barProgram = 0;
    }

    // ---------------------------------------------------------------- state save and restore

    /** Everything the replay touches, saved from GL and put back, so the game's own state cache stays true. */
    public static final class Saved {
        private final int program, vao, array, active, drawFb, readFb, logicMode, depthFunc, cullMode, frontFace;
        private final int[] tex = new int[16];
        private final int[] blend = new int[6];
        private final int[] viewport = new int[4];
        private final int[] scissorBox = new int[4];
        private final boolean blendOn, depthOn, depthMask, cullOn, scissorOn, logicOn, polyOn;
        private final boolean[] mask = new boolean[4];
        private final float[] clear = new float[4];
        private final double clearDepth;
        private final float polyFactor, polyUnits;
        private final int units;

        public Saved(int units) {
            this.units = Math.min(16, units);
            program = glGetInteger(GL_CURRENT_PROGRAM);
            vao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
            array = glGetInteger(GL_ARRAY_BUFFER_BINDING);
            active = glGetInteger(GL_ACTIVE_TEXTURE);
            for (int u = 0; u < this.units; u++) {
                glActiveTexture(GL_TEXTURE0 + u);
                tex[u] = glGetInteger(GL_TEXTURE_BINDING_2D);
            }
            glActiveTexture(active);
            drawFb = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
            readFb = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
            blendOn = glIsEnabled(GL_BLEND);
            blend[0] = glGetInteger(GL_BLEND_SRC_RGB);
            blend[1] = glGetInteger(GL_BLEND_DST_RGB);
            blend[2] = glGetInteger(GL_BLEND_SRC_ALPHA);
            blend[3] = glGetInteger(GL_BLEND_DST_ALPHA);
            blend[4] = glGetInteger(GL_BLEND_EQUATION_RGB);
            blend[5] = glGetInteger(GL_BLEND_EQUATION_ALPHA);
            depthOn = glIsEnabled(GL_DEPTH_TEST);
            depthFunc = glGetInteger(GL_DEPTH_FUNC);
            depthMask = glGetBoolean(GL_DEPTH_WRITEMASK);
            cullOn = glIsEnabled(GL_CULL_FACE);
            cullMode = glGetInteger(GL_CULL_FACE_MODE);
            frontFace = glGetInteger(GL_FRONT_FACE);
            scissorOn = glIsEnabled(GL_SCISSOR_TEST);
            logicOn = glIsEnabled(GL_COLOR_LOGIC_OP);
            logicMode = glGetInteger(GL_LOGIC_OP_MODE);
            polyOn = glIsEnabled(GL_POLYGON_OFFSET_FILL);
            polyFactor = glGetFloat(GL_POLYGON_OFFSET_FACTOR);
            polyUnits = glGetFloat(GL_POLYGON_OFFSET_UNITS);
            try (MemoryStack st = MemoryStack.stackPush()) {
                IntBuffer ib = st.mallocInt(4);
                glGetIntegerv(GL_VIEWPORT, ib);
                ib.get(viewport);
                ib.clear();
                glGetIntegerv(GL_SCISSOR_BOX, ib);
                ib.get(scissorBox);
                ByteBuffer bb = st.malloc(4);
                glGetBooleanv(GL_COLOR_WRITEMASK, bb);
                for (int i = 0; i < 4; i++) {
                    mask[i] = bb.get(i) != 0;
                }
                FloatBuffer fb = st.mallocFloat(4);
                glGetFloatv(GL_COLOR_CLEAR_VALUE, fb);
                fb.get(clear);
            }
            clearDepth = glGetDouble(GL_DEPTH_CLEAR_VALUE);
        }

        /**
         * Binds what was bound before. A name that is gone since (the early screen laid out again for a new window size
         * deletes the replay's objects, which the frames before the hand-over left bound) binds 0 instead of failing with
         * GL_INVALID_OPERATION.
         */
        public void restore() {
            glUseProgram(program == 0 || glIsProgram(program) ? program : 0);
            glBindVertexArray(vao == 0 || glIsVertexArray(vao) ? vao : 0);
            glBindBuffer(GL_ARRAY_BUFFER, array == 0 || glIsBuffer(array) ? array : 0);
            for (int u = 0; u < units; u++) {
                glActiveTexture(GL_TEXTURE0 + u);
                glBindTexture(GL_TEXTURE_2D, tex[u] == 0 || glIsTexture(tex[u]) ? tex[u] : 0);
            }
            glActiveTexture(active);
            glBindFramebuffer(GL_DRAW_FRAMEBUFFER, drawFb == 0 || glIsFramebuffer(drawFb) ? drawFb : 0);
            glBindFramebuffer(GL_READ_FRAMEBUFFER, readFb == 0 || glIsFramebuffer(readFb) ? readFb : 0);
            toggle(GL_BLEND, blendOn);
            glBlendFuncSeparate(blend[0], blend[1], blend[2], blend[3]);
            glBlendEquationSeparate(blend[4], blend[5]);
            toggle(GL_DEPTH_TEST, depthOn);
            glDepthFunc(depthFunc);
            glDepthMask(depthMask);
            toggle(GL_CULL_FACE, cullOn);
            glCullFace(cullMode);
            glFrontFace(frontFace);
            toggle(GL_SCISSOR_TEST, scissorOn);
            glScissor(scissorBox[0], scissorBox[1], scissorBox[2], scissorBox[3]);
            toggle(GL_COLOR_LOGIC_OP, logicOn);
            glLogicOp(logicMode);
            toggle(GL_POLYGON_OFFSET_FILL, polyOn);
            glPolygonOffset(polyFactor, polyUnits);
            glViewport(viewport[0], viewport[1], viewport[2], viewport[3]);
            glColorMask(mask[0], mask[1], mask[2], mask[3]);
            glClearColor(clear[0], clear[1], clear[2], clear[3]);
            glClearDepth(clearDepth);
        }
    }

    /** Highest texture unit the scene uses, plus one. */
    public int unitsUsed() {
        int n = 1;
        for (List<Scene.Op> f : s.frames) {
            for (Scene.Op o : f) {
                for (Scene.Tex t : o.tex) {
                    n = Math.max(n, t.unit + 1);
                }
            }
        }
        return n;
    }
}
