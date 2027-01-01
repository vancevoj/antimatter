package rip.antimatter.early;

import org.lwjgl.BufferUtils;
import org.lwjgl.system.MemoryStack;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.lwjgl.opengl.GL32C.*;

/**
 * Records GL work into a {@link Scene} while the game draws a screen into a recording target. Called from the game's
 * own draw and clear entry points (GlStateManager), so it sees exactly what reaches the GPU: program, uniforms read back
 * from the program, textures and their sampling state, blend, depth, cull, mask and scissor state, and the vertex and
 * index bytes read back from the buffers. Anything it cannot reproduce exactly makes the recording refuse itself.
 */
public final class GlCapture {
    public final Scene scene = new Scene();
    private final int target;
    private final Map<Integer, Integer> programs = new HashMap<>();
    /** GL texture id to scene index; captured once at {@link #finishTextures()}. */
    private final Map<Integer, Integer> textures = new LinkedHashMap<>();
    private final Map<Integer, Boolean> textureMipmapped = new HashMap<>();
    private List<Scene.Op> out;
    private String refusal;
    private int tag = Scene.TAG_NONE;
    private int panoDraws;
    /** Which look of NeoForge's blinking update mark the current pass draws (its clock is pinned to it). */
    public int blinkPhase;
    /** Title extras: the index of the widget whose draws are tagged {@link Scene#TAG_WIDGET} now. */
    public int widgetIndex;

    /** Offscreen framebuffers by GL id, to their target index (1..n). */
    private final Map<Integer, Integer> fbos = new HashMap<>();
    /** Texture GL ids that are framebuffer attachments: drawn by the replay, never stored. */
    private final java.util.Set<Integer> targetTextures = new java.util.HashSet<>();

    public GlCapture(int targetFramebuffer) {
        this.target = targetFramebuffer;
        int[] att = attachments(targetFramebuffer);
        if (att[0] > 0) {
            scene.mainColorTex = renderTexture(att[0]);
        }
        if (att[1] > 0) {
            scene.mainDepthTex = renderTexture(att[1]);
        }
    }

    /** {colour texture, depth texture, depth renderbuffer} of a framebuffer (0 when none). */
    private int[] attachments(int fb) {
        int prev = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
        glBindFramebuffer(GL_READ_FRAMEBUFFER, fb);
        try {
            int[] r = new int[3];
            if (glGetFramebufferAttachmentParameteri(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) == GL_TEXTURE) {
                r[0] = glGetFramebufferAttachmentParameteri(GL_READ_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
            }
            int dt = glGetFramebufferAttachmentParameteri(GL_READ_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE);
            int dn = glGetFramebufferAttachmentParameteri(GL_READ_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
            if (dt == GL_TEXTURE) {
                r[1] = dn;
            } else if (dt == GL_RENDERBUFFER) {
                r[2] = dn;
            }
            return r;
        } finally {
            glBindFramebuffer(GL_READ_FRAMEBUFFER, prev);
        }
    }

    private int renderTexture(int id) {
        targetTextures.add(id);
        Integer idx = textures.get(id);
        if (idx == null) {
            idx = textures.size();
            textures.put(id, idx);
        }
        return idx;
    }

    /** Target index of a framebuffer: 0 for the frame itself, 1..n for offscreen ones (recorded on first sight). */
    private int targetOf(int fb) {
        if (fb == target) {
            return 0;
        }
        if (fb == 0) {
            refuse("draw into the window's own framebuffer while drawing the screen");
            return -1;
        }
        Integer known = fbos.get(fb);
        if (known != null) {
            return known;
        }
        if (finished) {
            // A pass after the scene was completed (the static check a second later) only compares pixels: a
            // framebuffer first seen there (a cache that filled meanwhile, like the GUI item icon atlas) is drawn but
            // never added to the scene, whose textures are final.
            return -1;
        }
        int[] att = attachments(fb);
        Scene.Fbo f = new Scene.Fbo();
        int sizeTex = att[0] > 0 ? att[0] : att[1];
        if (sizeTex <= 0) {
            refuse("offscreen framebuffer without a texture");
            return -1;
        }
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int prev = glGetInteger(GL_TEXTURE_BINDING_2D);
        glBindTexture(GL_TEXTURE_2D, sizeTex);
        f.w = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH);
        f.h = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
        glBindTexture(GL_TEXTURE_2D, prev);
        glActiveTexture(active);
        if (att[0] > 0) {
            f.color = renderTexture(att[0]);
        }
        if (att[1] > 0) {
            f.depth = renderTexture(att[1]);
        }
        if (att[2] > 0) {
            int prevRb = glGetInteger(GL_RENDERBUFFER_BINDING);
            glBindRenderbuffer(GL_RENDERBUFFER, att[2]);
            f.depthRenderbuffer = glGetRenderbufferParameteri(GL_RENDERBUFFER, GL_RENDERBUFFER_INTERNAL_FORMAT);
            glBindRenderbuffer(GL_RENDERBUFFER, prevRb);
        }
        int idx = scene.fbos.size() + 1;
        scene.fbos.add(f);
        fbos.put(fb, idx);
        return idx;
    }

    /** A framebuffer blit (render targets copied into each other). */
    public void onBlit(int sx0, int sy0, int sx1, int sy1, int dx0, int dy0, int dx1, int dy1, int mask, int filter) {
        if (out == null || refusal != null) {
            return;
        }
        Scene.Op o = new Scene.Op();
        o.type = Scene.OP_BLIT;
        common(o);
        o.target = targetOf(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING));
        o.blitSource = targetOf(glGetInteger(GL_READ_FRAMEBUFFER_BINDING));
        if (o.target < 0 || o.blitSource < 0) {
            return;
        }
        o.blitSrc = new int[]{sx0, sy0, sx1, sy1};
        o.blitDst = new int[]{dx0, dy0, dx1, dy1};
        o.blitMask = mask;
        o.blitFilter = filter;
        out.add(o);
    }

    /** Copies from the framebuffer into a texture are not reproduced. */
    public void onCopyTexture() {
        if (out != null) {
            refuse("framebuffer copied into a texture");
        }
    }

    public void begin(List<Scene.Op> into) {
        this.out = into;
        this.tag = Scene.TAG_NONE;
        this.panoDraws = 0;
    }

    public void end() {
        this.out = null;
    }

    public void tag(int tag) {
        this.tag = tag;
        if (tag == Scene.TAG_PANORAMA) {
            panoDraws = 0;
        }
    }

    public void refuse(String why) {
        if (refusal == null) {
            refusal = why + caller();
        }
    }

    /** Where the refused call came from: the first frames outside the game's GL wrappers (names the mod). */
    private static String caller() {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            String c = e.getClassName();
            if (c.startsWith("java.") || c.startsWith("jdk.") || c.matches("rip\\.antimatter\\.(?!shaders\\.).*") || c.startsWith("org.lwjgl.")
                    || c.startsWith("com.mojang.blaze3d.") || c.startsWith("org.spongepowered.")) {
                continue;
            }
            sb.append(n == 0 ? " (from " : " < ").append(c.substring(c.lastIndexOf('.') + 1)).append('.').append(e.getMethodName());
            if (++n == 4) {
                break;
            }
        }
        return n == 0 ? "" : sb.append(')').toString();
    }

    public String refusal() {
        if (refusal == null && scene.endsOffscreen()) {
            // A mod that binds the game's main render target itself (a menu blur's post chain ends that way) sends
            // the rest of the screen, widgets and logo included, into a framebuffer the recording never shows: the
            // replay would show the background alone (seen on the large test modpack's FancyMenu title).
            return "the screen ends in another framebuffer (a mod binds the game's main render target while the screen draws)";
        }
        return refusal;
    }

    // ---------------------------------------------------------------- clears and draws

    public void onClear(int mask) {
        if (out == null || refusal != null) {
            return;
        }
        int t = targetOf(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING));
        if (t < 0) {
            return;
        }
        Scene.Op o = new Scene.Op();
        o.type = Scene.OP_CLEAR;
        o.target = t;
        common(o);
        o.clearMask = mask;
        try (MemoryStack st = MemoryStack.stackPush()) {
            FloatBuffer c = st.mallocFloat(4);
            glGetFloatv(GL_COLOR_CLEAR_VALUE, c);
            c.get(o.clearColor);
        }
        o.clearDepth = glGetDouble(GL_DEPTH_CLEAR_VALUE);
        out.add(o);
    }

    public void onDraw(int mode, int count, int indexType, long indices) {
        if (out == null || refusal != null) {
            return;
        }
        try {
            draw(mode, count, indexType, indices);
        } catch (Throwable t) {
            refuse("capture failed: " + t);
        }
    }

    private void draw(int mode, int count, int indexType, long indices) {
        int drawTarget = targetOf(glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING));
        if (drawTarget < 0) {
            return;
        }
        if (glIsEnabled(GL_STENCIL_TEST)) {
            refuse("stencil test");
            return;
        }
        if (glIsEnabled(GL_FRAMEBUFFER_SRGB)) {
            refuse("sRGB framebuffer");
            return;
        }
        int prog = glGetInteger(GL_CURRENT_PROGRAM);
        if (prog == 0) {
            refuse("draw without a program");
            return;
        }
        Scene.Op o = new Scene.Op();
        o.type = Scene.OP_DRAW;
        o.target = drawTarget;
        common(o);
        o.program = program(prog);
        o.tag = tag;
        if (tag == Scene.TAG_PANORAMA) {
            o.panoPass = panoDraws / 6;
            panoDraws++;
        } else if (tag == Scene.TAG_BLINK) {
            o.panoPass = blinkPhase;
        } else if (tag == Scene.TAG_WIDGET) {
            o.panoPass = widgetIndex;
        }
        uniformsAndTextures(prog, o);
        o.blend = glIsEnabled(GL_BLEND);
        o.srcRGB = glGetInteger(GL_BLEND_SRC_RGB);
        o.dstRGB = glGetInteger(GL_BLEND_DST_RGB);
        o.srcA = glGetInteger(GL_BLEND_SRC_ALPHA);
        o.dstA = glGetInteger(GL_BLEND_DST_ALPHA);
        o.eqRGB = glGetInteger(GL_BLEND_EQUATION_RGB);
        o.eqA = glGetInteger(GL_BLEND_EQUATION_ALPHA);
        o.depthTest = glIsEnabled(GL_DEPTH_TEST);
        o.depthFunc = glGetInteger(GL_DEPTH_FUNC);
        o.cull = glIsEnabled(GL_CULL_FACE);
        o.cullMode = glGetInteger(GL_CULL_FACE_MODE);
        o.frontFace = glGetInteger(GL_FRONT_FACE);
        o.logicOp = glIsEnabled(GL_COLOR_LOGIC_OP);
        o.logicOpMode = glGetInteger(GL_LOGIC_OP_MODE);
        o.polyFill = glIsEnabled(GL_POLYGON_OFFSET_FILL);
        o.polyFactor = glGetFloat(GL_POLYGON_OFFSET_FACTOR);
        o.polyUnits = glGetFloat(GL_POLYGON_OFFSET_UNITS);
        vertices(o, mode, count, indexType, indices);
        if (refusal == null) {
            out.add(o);
        }
    }

    private static void common(Scene.Op o) {
        try (MemoryStack st = MemoryStack.stackPush()) {
            IntBuffer v = st.mallocInt(4);
            glGetIntegerv(GL_VIEWPORT, v);
            v.get(o.viewport);
            o.scissor = glIsEnabled(GL_SCISSOR_TEST);
            v.clear();
            glGetIntegerv(GL_SCISSOR_BOX, v);
            v.get(o.scissorBox);
            ByteBuffer b = st.malloc(4);
            glGetBooleanv(GL_COLOR_WRITEMASK, b);
            for (int i = 0; i < 4; i++) {
                o.colorMask[i] = b.get(i) != 0;
            }
        }
        o.depthMask = glGetBoolean(GL_DEPTH_WRITEMASK);
    }

    private int program(int prog) {
        Integer known = programs.get(prog);
        if (known != null) {
            return known;
        }
        Scene.Program p = new Scene.Program();
        try (MemoryStack st = MemoryStack.stackPush()) {
            int n = glGetProgrami(prog, GL_ATTACHED_SHADERS);
            IntBuffer count = st.mallocInt(1);
            IntBuffer shaders = st.mallocInt(Math.max(1, n));
            glGetAttachedShaders(prog, count, shaders);
            int k = count.get(0);
            p.shaderTypes = new int[k];
            p.sources = new String[k];
            for (int i = 0; i < k; i++) {
                int sh = shaders.get(i);
                p.shaderTypes[i] = glGetShaderi(sh, GL_SHADER_TYPE);
                int len = glGetShaderi(sh, GL_SHADER_SOURCE_LENGTH);
                p.sources[i] = glGetShaderSource(sh, Math.max(1, len));
                if (p.sources[i] == null || p.sources[i].isEmpty()) {
                    refuse("driver returned no shader source");
                }
            }
            int na = glGetProgrami(prog, GL_ACTIVE_ATTRIBUTES);
            List<String> names = new ArrayList<>();
            List<Integer> locs = new ArrayList<>();
            IntBuffer size = st.mallocInt(1);
            IntBuffer type = st.mallocInt(1);
            for (int i = 0; i < na; i++) {
                String name = glGetActiveAttrib(prog, i, 256, size, type);
                if (name.startsWith("gl_")) {
                    continue;
                }
                names.add(name);
                locs.add(glGetAttribLocation(prog, name));
            }
            p.attribNames = names.toArray(String[]::new);
            p.attribLocs = locs.stream().mapToInt(Integer::intValue).toArray();
        }
        int idx = scene.programs.size();
        scene.programs.add(p);
        programs.put(prog, idx);
        return idx;
    }

    private void uniformsAndTextures(int prog, Scene.Op o) {
        List<Scene.Uniform> us = new ArrayList<>();
        List<Scene.Tex> ts = new ArrayList<>();
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        try (MemoryStack st = MemoryStack.stackPush()) {
            int n = glGetProgrami(prog, GL_ACTIVE_UNIFORMS);
            IntBuffer size = st.mallocInt(1);
            IntBuffer type = st.mallocInt(1);
            for (int i = 0; i < n; i++) {
                String name = glGetActiveUniform(prog, i, 256, size, type);
                if (name.startsWith("gl_")) {
                    continue;
                }
                int t = type.get(0);
                int arr = size.get(0);
                String base = name.endsWith("[0]") ? name.substring(0, name.length() - 3) : name;
                for (int e = 0; e < arr; e++) {
                    String en = arr > 1 || name.endsWith("[0]") ? base + "[" + e + "]" : name;
                    int loc = glGetUniformLocation(prog, en);
                    if (loc < 0) {
                        continue;
                    }
                    Scene.Uniform u = new Scene.Uniform();
                    u.name = en;
                    u.type = t;
                    int comps = Uniforms.floatComponents(t);
                    if (comps > 0) {
                        FloatBuffer fb = st.mallocFloat(comps);
                        glGetUniformfv(prog, loc, fb);
                        u.f = new float[comps];
                        fb.get(u.f);
                    } else {
                        int ic = Uniforms.intComponents(t);
                        if (ic <= 0) {
                            refuse("uniform type 0x" + Integer.toHexString(t) + " (" + en + ")");
                            return;
                        }
                        IntBuffer ib = st.mallocInt(ic);
                        glGetUniformiv(prog, loc, ib);
                        u.i = new int[ic];
                        ib.get(u.i);
                        if (Uniforms.isSampler(t)) {
                            if (t != GL_SAMPLER_2D) {
                                refuse("sampler type 0x" + Integer.toHexString(t));
                                return;
                            }
                            ts.add(texture(u.i[0]));
                        }
                    }
                    us.add(u);
                }
            }
        } finally {
            glActiveTexture(active);
        }
        o.uniforms = us.toArray(Scene.Uniform[]::new);
        o.tex = ts.toArray(Scene.Tex[]::new);
    }

    private Scene.Tex texture(int unit) {
        glActiveTexture(GL_TEXTURE0 + unit);
        int id = glGetInteger(GL_TEXTURE_BINDING_2D);
        Scene.Tex t = new Scene.Tex();
        t.unit = unit;
        if (id == 0) {
            t.texture = -1;
            return t;
        }
        Integer idx = textures.get(id);
        if (idx == null) {
            idx = textures.size();
            textures.put(id, idx);
        }
        t.texture = idx;
        t.minFilter = glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER);
        t.magFilter = glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER);
        t.wrapS = glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S);
        t.wrapT = glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T);
        boolean mip = t.minFilter != GL_NEAREST && t.minFilter != GL_LINEAR;
        textureMipmapped.merge(id, mip, Boolean::logicalOr);
        return t;
    }

    private void vertices(Scene.Op o, int mode, int count, int indexType, long indices) {
        int isz = indexType == GL_UNSIGNED_INT ? 4 : indexType == GL_UNSIGNED_SHORT ? 2 : indexType == GL_UNSIGNED_BYTE ? 1 : 0;
        if (isz == 0) {
            refuse("index type 0x" + Integer.toHexString(indexType));
            return;
        }
        int ebo = glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING);
        if (ebo == 0) {
            refuse("client-side index array");
            return;
        }
        o.mode = mode;
        o.count = count;
        o.indexType = indexType;
        o.indices = readBuffer(ebo, indices, (long) count * isz);
        ByteBuffer ib = ByteBuffer.wrap(o.indices).order(java.nio.ByteOrder.nativeOrder());
        long maxIndex = 0, minIndex = Long.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            long v = isz == 4 ? (ib.getInt(i * 4) & 0xFFFFFFFFL) : isz == 2 ? (ib.getShort(i * 2) & 0xFFFF) : (ib.get(i) & 0xFF);
            maxIndex = Math.max(maxIndex, v);
            minIndex = Math.min(minIndex, v);
        }
        if (count == 0) {
            minIndex = 0;
        }
        // Only the vertices this draw uses are kept, its indices counted from the first of them: a draw from a big
        // shared buffer (GUI batching keeps one growing buffer for the frame) stays small.
        if (minIndex > 0) {
            for (int i = 0; i < count; i++) {
                if (isz == 4) {
                    ib.putInt(i * 4, (int) ((ib.getInt(i * 4) & 0xFFFFFFFFL) - minIndex));
                } else if (isz == 2) {
                    ib.putShort(i * 2, (short) ((ib.getShort(i * 2) & 0xFFFF) - minIndex));
                } else {
                    ib.put(i, (byte) ((ib.get(i) & 0xFF) - minIndex));
                }
            }
        }
        int maxAttribs = Math.min(16, glGetInteger(GL_MAX_VERTEX_ATTRIBS));
        List<Scene.Attrib> as = new ArrayList<>();
        Map<Integer, long[]> ranges = new LinkedHashMap<>();
        for (int i = 0; i < maxAttribs; i++) {
            if (glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_ENABLED) == 0) {
                continue;
            }
            Scene.Attrib a = new Scene.Attrib();
            a.index = i;
            int buf = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_BUFFER_BINDING);
            if (buf == 0) {
                refuse("client-side vertex array");
                return;
            }
            a.size = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_SIZE);
            a.type = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_TYPE);
            a.normalized = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_NORMALIZED) != 0;
            a.integer = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_INTEGER) != 0;
            int elem = a.size * typeSize(a.type);
            a.stride = glGetVertexAttribi(i, GL_VERTEX_ATTRIB_ARRAY_STRIDE);
            if (a.stride == 0) {
                a.stride = elem;
            }
            a.offset = glGetVertexAttribPointer(i, GL_VERTEX_ATTRIB_ARRAY_POINTER) + minIndex * a.stride;
            long end = a.offset + (maxIndex - minIndex) * a.stride + elem;
            long[] r = ranges.computeIfAbsent(buf, k -> new long[]{Long.MAX_VALUE, 0});
            r[0] = Math.min(r[0], a.offset);
            r[1] = Math.max(r[1], end);
            a.buffer = buf;
            as.add(a);
        }
        List<Integer> bufs = new ArrayList<>(ranges.keySet());
        o.buffers = new byte[bufs.size()][];
        for (int b = 0; b < bufs.size(); b++) {
            long[] r = ranges.get(bufs.get(b));
            o.buffers[b] = readBuffer(bufs.get(b), r[0], r[1] - r[0]);
            for (Scene.Attrib a : as) {
                if (a.buffer == bufs.get(b)) {
                    a.buffer = -1 - b;
                    a.offset -= r[0];
                }
            }
        }
        for (Scene.Attrib a : as) {
            a.buffer = -1 - a.buffer;
        }
        o.attribs = as.toArray(Scene.Attrib[]::new);
    }

    private static int typeSize(int type) {
        return switch (type) {
            case GL_BYTE, GL_UNSIGNED_BYTE -> 1;
            case GL_SHORT, GL_UNSIGNED_SHORT, GL_HALF_FLOAT -> 2;
            case GL_DOUBLE -> 8;
            default -> 4;
        };
    }

    private static byte[] readBuffer(int buffer, long offset, long length) {
        int prev = glGetInteger(GL_COPY_READ_BUFFER);
        glBindBuffer(GL_COPY_READ_BUFFER, buffer);
        try {
            long size = glGetBufferParameteri(GL_COPY_READ_BUFFER, GL_BUFFER_SIZE);
            long len = Math.max(0, Math.min(length, size - offset));
            ByteBuffer bb = BufferUtils.createByteBuffer((int) len);
            glGetBufferSubData(GL_COPY_READ_BUFFER, offset, bb);
            byte[] out = new byte[(int) len];
            bb.get(out);
            return out;
        } finally {
            glBindBuffer(GL_COPY_READ_BUFFER, prev);
        }
    }

    // ---------------------------------------------------------------- textures

    private boolean finished;

    /** Reads every texture the recording used, in the order of first use. */
    public void finishTextures() {
        finished = true;
        if (refusal != null) {
            return;
        }
        int active = glGetInteger(GL_ACTIVE_TEXTURE);
        glActiveTexture(GL_TEXTURE0);
        int prev = glGetInteger(GL_TEXTURE_BINDING_2D);
        int[] pack = {glGetInteger(GL_PACK_ALIGNMENT), glGetInteger(GL_PACK_ROW_LENGTH), glGetInteger(GL_PACK_SKIP_ROWS),
                glGetInteger(GL_PACK_SKIP_PIXELS), glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING)};
        glPixelStorei(GL_PACK_ALIGNMENT, 4);
        glPixelStorei(GL_PACK_ROW_LENGTH, 0);
        glPixelStorei(GL_PACK_SKIP_ROWS, 0);
        glPixelStorei(GL_PACK_SKIP_PIXELS, 0);
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
        try {
            for (Map.Entry<Integer, Integer> e : textures.entrySet()) {
                glBindTexture(GL_TEXTURE_2D, e.getKey());
                Scene.Texture t = new Scene.Texture();
                t.w = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_WIDTH);
                t.h = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_HEIGHT);
                t.internalFormat = glGetTexLevelParameteri(GL_TEXTURE_2D, 0, GL_TEXTURE_INTERNAL_FORMAT);
                if (targetTextures.contains(e.getKey())) {
                    t.renderTarget = true;
                    if (!Uniforms.colorFormat(t.internalFormat) && !Uniforms.depthFormat(t.internalFormat)) {
                        refuse("render target format 0x" + Integer.toHexString(t.internalFormat));
                        return;
                    }
                    scene.textures.add(t);
                    continue;
                }
                // Depth textures are sampled too (Antimatter's own GUI item icons keep each icon's depth in one):
                // stored as one float per texel, uploaded back as depth.
                boolean depth = Uniforms.depthFormat(t.internalFormat);
                if (!Uniforms.colorFormat(t.internalFormat) && !depth) {
                    refuse("texture format 0x" + Integer.toHexString(t.internalFormat));
                    return;
                }
                int levels = 1;
                if (textureMipmapped.getOrDefault(e.getKey(), false)) {
                    int max = Math.min(16, glGetTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAX_LEVEL));
                    while (levels <= max && glGetTexLevelParameteri(GL_TEXTURE_2D, levels, GL_TEXTURE_WIDTH) > 0) {
                        levels++;
                    }
                }
                t.lw = new int[levels];
                t.lh = new int[levels];
                t.levels = new byte[levels][];
                for (int l = 0; l < levels; l++) {
                    int w = glGetTexLevelParameteri(GL_TEXTURE_2D, l, GL_TEXTURE_WIDTH);
                    int h = glGetTexLevelParameteri(GL_TEXTURE_2D, l, GL_TEXTURE_HEIGHT);
                    ByteBuffer bb = BufferUtils.createByteBuffer(w * h * 4);
                    glGetTexImage(GL_TEXTURE_2D, l, depth ? GL_DEPTH_COMPONENT : GL_RGBA, depth ? GL_FLOAT : GL_UNSIGNED_BYTE, bb);
                    t.lw[l] = w;
                    t.lh[l] = h;
                    t.levels[l] = new byte[w * h * 4];
                    bb.get(t.levels[l]);
                }
                scene.textures.add(t);
            }
        } finally {
            glBindTexture(GL_TEXTURE_2D, prev);
            glActiveTexture(active);
            glPixelStorei(GL_PACK_ALIGNMENT, pack[0]);
            glPixelStorei(GL_PACK_ROW_LENGTH, pack[1]);
            glPixelStorei(GL_PACK_SKIP_ROWS, pack[2]);
            glPixelStorei(GL_PACK_SKIP_PIXELS, pack[3]);
            glBindBuffer(GL_PIXEL_PACK_BUFFER, pack[4]);
        }
    }
}
