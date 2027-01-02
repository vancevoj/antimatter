package rip.antimatter.gl;

import rip.antimatter.core.*;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

import java.nio.*;

import static rip.antimatter.gl.State.*;

/**
 * Stands between the game and OpenGL. Every call the game makes to LWJGL's GL classes comes here instead (install/Redirect changes the
 * calls, by name and shape): settings and matrices are only noted ({@link State}), small draws are collected ({@link Batcher}), and
 * everything else first sends what waits and then goes on to LWJGL.
 */
public final class GL {
    private static final FloatBuffer F16 = BufferUtils.createFloatBuffer(16);
    private static final float[] M = new float[16];

    private GL() {
    }

    // ---- for our own drawing code

    /** Draws what waits and brings OpenGL up to date, for a draw of our own or one we know nothing about. */
    public static void sync() {
        Batcher.flush();
        applyAll();
    }

    /** Reapply the game's matrices after a loading screen uses the context directly. */
    public static void afterSplash() {
        Batcher.flush();
        State.restoreMatrices();
    }

    /** Only draws what waits. */
    public static void flush() { Batcher.flush(); }

    /** Between begin and end lies one thing (a mob, a chest, an item). Solid parts of different things may be drawn in any order. */
    public static void object(boolean begin) { Batcher.object(begin); }

    /** What is drawn now lies flat on something solid (shadows, writing, glowing eyes), so its order does not matter either. */
    public static void decal(int more) { Batcher.decal += more; }

    /** What is drawn now has no half transparent pixels, although blending is on. */
    public static void solid(int more) { Batcher.solid += more; }

    public static void color(float[] to) {
        to[0] = red;
        to[1] = green;
        to[2] = blue;
        to[3] = alpha;
    }

    /** The current matrix of the model, to work on without the stack. */
    public static void model(float[] to) { System.arraycopy(MODEL.m, MODEL.p, to, 0, 16); }

    public static void model(float[] m, int p) {
        System.arraycopy(m, p, MODEL.m, MODEL.p, 16);
        MODEL.version++;
    }

    public static Mat models() { return MODEL; }

    /** A part of a model, placed by the current matrix. */
    public static void shape(Shape s) {
        if (s.faces == 0) return;
        Batcher.Batch b = Feature.MODEL_FAST.on() ? Batcher.batch(7, s.faces * 4) : null;
        if (b != null) shape(b, s, MODEL.m, MODEL.p);
        else draw(7, plain(s), s.faces * 4, MODEL_LAYOUT);
    }

    /** For our own buffers after {@link #sync()}: OpenGL gets the current matrix moved by x, y, z and made larger by a hair around that point. */
    public static void place(float x, float y, float z, float larger) {
        System.arraycopy(MODEL.m, MODEL.p, M, 0, 16);
        Mat.translate(M, 0, x, y, z);
        if (larger != 1) Mat.scale(M, 0, larger, larger, larger);
        loadModel(M, 0);
    }

    /** RenderChunk translates the camera first, then multiplies by a fixed matrix. Keep both roundings. */
    public static void placeSection(float x, float y, float z) {
        sectionMatrix(x,y,z,null);
    }

    private static final float[] clipSection = new float[16];

    public static void sectionMatrix(float x,float y,float z,FloatBuffer target) {
        final float scale = 1.000001f, offset = 8 * (scale - 1);
        System.arraycopy(MODEL.m, MODEL.p, M, 0, 16);
        Mat.translate(M, 0, x, y, z);
        Mat.translate(M, 0, offset, offset, offset);
        Mat.scale(M, 0, scale, scale, scale);
        if (target==null) loadModel(M,0);
        else {
            Mat.multiply(PROJECTION.m,PROJECTION.p,M,0,clipSection,0);
            target.put(M,0,16);
            target.put(clipSection,0,16);
        }
    }

    /** The old client first moves a group of display lists, then translates and expands each section.
     * Keep the three separate translations. Combining them moves shared edges by a fraction of a pixel. */
    public static void placeList(float x, float y, float z) {
        System.arraycopy(MODEL.m, MODEL.p, M, 0, 16);
        Mat.translate(M, 0, x, y, z);
        Mat.translate(M, 0, -8, -8, -8);
        Mat.scale(M, 0, 1.000001f, 1.000001f, 1.000001f);
        Mat.translate(M, 0, 8, 8, 8);
        loadModel(M, 0);
    }

    /** After draws of our own with colors in their vertices. */
    public static void drawn() { forgetVertexValues(); }

    /** Where the camera is, in the space the current matrix turns into the space of the eye. */
    public static void eye(double[] to) {
        float[] m = MODEL.m;
        int p = MODEL.p;
        double a = m[p], b = m[p + 4], c = m[p + 8], d = m[p + 1], e = m[p + 5], f = m[p + 9], g = m[p + 2], h = m[p + 6], i = m[p + 10], x = -m[p + 12], y = -m[p + 13], z = -m[p + 14];
        double c0 = e * i - f * h, c1 = f * g - d * i, c2 = d * h - e * g, r = 1 / (a * c0 + b * c1 + c * c2);
        to[0] = (c0 * x + (c * h - b * i) * y + (b * f - c * e) * z) * r;
        to[1] = (c1 * x + (a * i - c * g) * y + (c * d - a * f) * z) * r;
        to[2] = (c2 * x + (b * g - a * h) * y + (a * e - b * d) * z) * r;
    }

    /** A whole section must be beyond the linear fog plane, including the camera offset and a border for models. */
    public static boolean inFog(double x, double y, double z) {
        if ((want[CAPS] & B_FOG) == 0 || want[FMODE] != GL11.GL_LINEAR) return false;
        float end = Float.intBitsToFloat(want[FEND]);
        if (end <= 0) return false;
        int i = MODEL.p;
        float[] m = MODEL.m;
        double a = m[i + 2], b = m[i + 6], c = m[i + 10];
        double nearest = Math.abs(a * x + b * y + c * z) - 9 * (Math.abs(a) + Math.abs(b) + Math.abs(c));
        return nearest > end;
    }

    private static final Layout MODEL_LAYOUT = new Layout(6, 0, -1, 3, -1, 5, true);
    private static ByteBuffer plain = BufferUtils.createByteBuffer(4096);
    private static float[] placed = new float[96];

    private static void shape(Batcher.Batch b, Shape s, float[] m, int p) {
        boolean async=Crowd.add(b,s,m,p);
        float[] c = s.corners, e = placed.length < c.length ? placed = new float[c.length * 2] : placed;
        float m0 = m[p], m1 = m[p + 1], m2 = m[p + 2], m4 = m[p + 4], m5 = m[p + 5], m6 = m[p + 6], m8 = m[p + 8], m9 = m[p + 9], m10 = m[p + 10], m12 = m[p + 12], m13 = m[p + 13], m14 = m[p + 14];
        if (!async) for (int i = 0; i < c.length; i += 3) {
            float x = c[i], y = c[i + 1], z = c[i + 2];
            e[i] = m0 * x + m4 * y + m8 * z + m12;
            e[i + 1] = m1 * x + m5 * y + m9 * z + m13;
            e[i + 2] = m2 * x + m6 * y + m10 * z + m14;
        }
        boolean lit = (want[CAPS] & B_LIGHTING) != 0, moved = !TEXTURE[0].isIdentity();
        float[] n = lit ? Batcher.normals() : null, normal = s.normal, t = TEXTURE[0].m;
        int[] v = b.v, corner = s.corner, uv = s.texture;
        int o = b.n, light = Batcher.light(), q = TEXTURE[0].p;
        float f = lit ? Batcher.rescale() : 1;
        if (!lit) Batcher.color(false, red, green, blue, alpha);
        for (int i = 0; i < s.faces; i++) {
            if (lit) {
                Batcher.shade(n, f, normal[i * 3], normal[i * 3 + 1], normal[i * 3 + 2]);
                Batcher.color(true, red, green, blue, alpha);
            }
            for (int k = i * 4; k < i * 4 + 4; k++) {
                if (!async) {
                    int a = corner[k];
                    v[o] = Float.floatToRawIntBits(e[a]);
                    v[o + 1] = Float.floatToRawIntBits(e[a + 1]);
                    v[o + 2] = Float.floatToRawIntBits(e[a + 2]);
                }
                v[o + 3] = Batcher.cr;
                v[o + 4] = Batcher.cg;
                v[o + 5] = Batcher.cb;
                v[o + 6] = Batcher.ca;
                if (moved) {
                    float x = Float.intBitsToFloat(uv[k * 2]), y = Float.intBitsToFloat(uv[k * 2 + 1]);
                    v[o + 7] = Float.floatToRawIntBits(t[q] * x + t[q + 4] * y + t[q + 12]);
                    v[o + 8] = Float.floatToRawIntBits(t[q + 1] * x + t[q + 5] * y + t[q + 13]);
                } else {
                    v[o + 7] = uv[k * 2];
                    v[o + 8] = uv[k * 2 + 1];
                }
                v[o + 9] = light;
                o += Batcher.V;
            }
        }
        b.n = o;
        Batcher.added();
    }

    private static ByteBuffer plain(Shape s) {
        if (plain.capacity() < s.faces * 96) plain = BufferUtils.createByteBuffer(s.faces * 192);
        plain.clear();
        for (int k = 0; k < s.faces * 4; k++) {
            int a = s.corner[k], f = k / 4 * 3;
            plain.putFloat(s.corners[a]).putFloat(s.corners[a + 1]).putFloat(s.corners[a + 2]).putInt(s.texture[k * 2]).putInt(s.texture[k * 2 + 1]);
            plain.put((byte) (s.normal[f] * 127)).put((byte) (s.normal[f + 1] * 127)).put((byte) (s.normal[f + 2] * 127)).put((byte) 0);
        }
        plain.flip();
        return plain;
    }

    private static int[] ints = new int[8192];
    private static final int[] tile=new int[20];
    private static final Layout TILE=new Layout(5,0,-1,3,-1,-1,true);

    /** Four position/UV pairs in the same order as the game's GUI sprites. */
    public static boolean sprite(float x,float y,float w,float h,float z,float u,float v,float endU,float endV) {
        if (!Feature.GL.on() || !Feature.HUD_BATCH.on() || darkening(TILE)) return false;
        for (int i=0;i<4;i++) {
            int j=i*5;
            boolean right=i==1 || i==2;
            tile[j]=Float.floatToRawIntBits(right?x+w:x);
            tile[j+1]=Float.floatToRawIntBits(i<2?y+h:y);
            tile[j+2]=Float.floatToRawIntBits(z);
            tile[j+3]=Float.floatToRawIntBits(right?endU:u);
            tile[j+4]=Float.floatToRawIntBits(i<2?endV:v);
        }
        Atlas.look(tile,4,TILE);
        Batcher.Batch b=Batcher.batch(7,4);
        if (b==null) return false;
        Batcher.add(b,tile,0,4,TILE);
        return true;
    }

    /** The vignette darkens the whole frame with the current color. */
    private static boolean darkening(Layout f) {
        return f.color < 0 && (want[CAPS] & (B_BLEND | B_LIGHTING)) == B_BLEND && want[SRC] == 0 && want[DST] == 769 && ((want[CAPS] & B_DEPTH) == 0 || want[DMASK] == 0);
    }

    /** What the game's Tessellator collected. */
    public static void draw(int mode, ByteBuffer data, int count, Layout f) {
        if (count <= 0) return;
        // Keep the original float color for a visible vignette. A batch rounds it to a vertex color.
        boolean dark = !listing && darkening(f);
        if (dark && red == 0 && green == 0 && blue == 0) return;
        if (!listing && !dark && f.known && count <= (Batcher.depth > 0 ? 16384 : 1024) && mode != 0 && mode != 2 && mode <= 9) {
            int n = count * f.size, prim = mode;
            if (ints.length < n) ints = new int[n * 2];
            int[] s = ints;
            Mem.copy(Mem.address(data), s, 0, n);
            if (mode == 7) Atlas.look(s, count, f);
            int c = count;
            if (mode != 7 && mode != 4 && mode != 1) {
                c = Batcher.loose(mode, s, count, f.size);
                if (c == 0) return;
                s = Batcher.out;
                prim = mode == 3 ? 1 : mode == 8 ? 7 : 4;
            }
            Batcher.Batch b = Batcher.batch(prim, c);
            if (b != null) {
                Batcher.add(b, s, 0, c, f);
                return;
            }
        }
        if (!listing) {
            if (f.known && mode == 7 && Atlas.watching() && count > 1024) {
                if (ints.length < count * f.size) ints = new int[count * f.size * 2];
                Mem.copy(Mem.address(data), ints, 0, count * f.size);
                Atlas.look(ints, count, f);
            }
            sync();
        }
        Batcher.direct++;
        int size = f.size * 4;
        data.position(f.position * 4);
        GL11.glVertexPointer(3, 5126, size, data);
        GL11.glEnableClientState(32884);
        if (f.color >= 0) {
            data.position(f.color * 4);
            GL11.glColorPointer(4, 5121, size, data);
            GL11.glEnableClientState(32886);
        }
        if (f.normal >= 0) {
            data.position(f.normal * 4);
            GL11.glNormalPointer(5120, size, data);
            GL11.glEnableClientState(32885);
        }
        if (f.texture >= 0) {
            data.position(f.texture * 4);
            GL11.glTexCoordPointer(2, 5126, size, data);
            GL11.glEnableClientState(32888);
        }
        if (f.light >= 0) {
            GL13.glClientActiveTexture(33985);
            data.position(f.light * 4);
            GL11.glTexCoordPointer(2, 5122, size, data);
            GL11.glEnableClientState(32888);
        }
        GL11.glDrawArrays(mode, 0, count);
        if (f.light >= 0) {
            GL11.glDisableClientState(32888);
            GL13.glClientActiveTexture(33984);
        }
        if (f.texture >= 0) GL11.glDisableClientState(32888);
        if (f.normal >= 0) GL11.glDisableClientState(32885);
        if (f.color >= 0) GL11.glDisableClientState(32886);
        GL11.glDisableClientState(32884);
        data.position(0);
        forgetVertexValues();
    }

    public static long activity() { return Batcher.batches+Batcher.direct; }

    public static String stats() { return "batches " + Batcher.batches + ", draws " + Batcher.draws + ", vertices " + Batcher.vertices + ", single " + Batcher.direct
            + ", spareKiB " + Batcher.VERTICES.retainedKiB() + ", allocatedKiB " + Batcher.VERTICES.allocatedKiB(); }

    // ---- switches

    private static void cap(int name, boolean on) {
        if (listing) {
            if (on) GL11.glEnable(name); else GL11.glDisable(name);
            return;
        }
        if (name == 3553) {
            set(TEX2D, on ? want[TEX2D] | 1 << unit : want[TEX2D] & ~(1 << unit));
            return;
        }
        int b = bit(name);
        if (b != 0) {
            if ((b & GENS) != 0 && unit != 0) sync();
            set(CAPS, on ? want[CAPS] | b : want[CAPS] & ~b);
            if (b == B_MATERIAL && on) material();
            return;
        }
        Batcher.flush();
        if (on) GL11.glEnable(name); else GL11.glDisable(name);
    }

    public static void glEnable(int name) { cap(name, true); }
    public static void glDisable(int name) { cap(name, false); }

    public static void glAlphaFunc(int func, float ref) {
        if (listing) { GL11.glAlphaFunc(func, ref); return; }
        set(ALPHA, func);
        set(REF, ref);
    }

    public static void glBlendFunc(int a, int b) { glBlendFuncSeparate(a, b, a, b); }

    public static void glBlendFuncSeparate(int a, int b, int c, int d) {
        if (listing) { GL14.glBlendFuncSeparate(a, b, c, d); return; }
        blendSeparate = true;
        set(SRC, a);
        set(DST, b);
        set(SRCA, c);
        set(DSTA, d);
    }

    public static void glBlendFuncSeparateEXT(int a, int b, int c, int d) {
        glBlendFuncSeparate(a, b, c, d);
        blendSeparate = false;
    }

    public static void glBlendEquation(int e) { set(EQUATION, e); }
    public static void glDepthFunc(int f) { if (listing) GL11.glDepthFunc(f); else set(DFUNC, f); }
    public static void glDepthMask(boolean on) { if (listing) GL11.glDepthMask(on); else set(DMASK, on ? 1 : 0); }
    public static void glCullFace(int f) { set(CULL, f); }
    public static void glPolygonOffset(float factor, float units) { set(OFACTOR, factor); set(OUNITS, units); }
    public static void glLogicOp(int op) { set(LOGIC, op); }
    public static void glShadeModel(int m) { if (listing) GL11.glShadeModel(m); else set(SHADE, m); }
    public static void glColorMask(boolean r, boolean g, boolean b, boolean a) { set(CMASK, (r ? 1 : 0) | (g ? 2 : 0) | (b ? 4 : 0) | (a ? 8 : 0)); }
    public static void glLineWidth(float w) { set(LINE, w); }

    public static void glPolygonMode(int face, int m) {
        if (face == 1032) { set(POLYGON, m); return; }
        sync();
        GL11.glPolygonMode(face, m);
    }

    // ---- fog

    public static void glFogi(int name, int v) {
        if (name == 2917) set(FMODE, v);
        else if (name == 34138) set(FDISTANCE, v);
        else { Batcher.flush(); GL11.glFogi(name, v); }
    }

    public static void glFogf(int name, float v) {
        if (name == 2914) set(FDENSITY, v);
        else if (name == 2915) set(FSTART, v);
        else if (name == 2916) set(FEND, v);
        else { Batcher.flush(); GL11.glFogf(name, v); }
    }

    public static void glFog(int name, FloatBuffer v) {
        if (name == 2918) {
            int p = v.position();
            set(FRED, v.get(p));
            set(FGREEN, v.get(p + 1));
            set(FBLUE, v.get(p + 2));
        } else { Batcher.flush(); GL11.glFog(name, v); }
    }

    // ---- lights

    public static void glLight(int which, int name, FloatBuffer v) {
        int i = which - 16384, part = name - 4608, p = v.position();
        if (i < 0 || i > 7 || part < 0 || part > 3) { sync(); GL11.glLight(which, name, v); return; }
        float[] l = light[i];
        float a = v.get(p), b = v.get(p + 1), c = v.get(p + 2), d = v.get(p + 3);
        if (part == 3) { // stays where it is while the matrix goes on
            float[] m = MODEL.m;
            int o = MODEL.p;
            float x = m[o] * a + m[o + 4] * b + m[o + 8] * c + m[o + 12] * d, y = m[o + 1] * a + m[o + 5] * b + m[o + 9] * c + m[o + 13] * d, z = m[o + 2] * a + m[o + 6] * b + m[o + 10] * c + m[o + 14] * d;
            d = m[o + 3] * a + m[o + 7] * b + m[o + 11] * c + m[o + 15] * d;
            a = x;
            b = y;
            c = z;
        }
        l[part * 4] = a;
        l[part * 4 + 1] = b;
        l[part * 4 + 2] = c;
        l[part * 4 + 3] = d;
    }

    public static void glLightModel(int name, FloatBuffer v) {
        if (name != 2899) { sync(); GL11.glLightModel(name, v); return; }
        for (int i = 0; i < 4; i++) ambient[i] = v.get(v.position() + i);
    }

    public static void glColorMaterial(int face, int m) {
        materialFace = face;
        materialMode = m;
        if ((want[CAPS] & B_MATERIAL) != 0) material();
    }

    /** While glColorMaterial is on, the material keeps the last color. */
    private static void material() {
        if (materialFace == 1029) return;
        float[] a = materialMode == 4609 ? null : materialAmbient, d = materialMode == 4608 ? null : materialDiffuse;
        if (a != null) { a[0] = red; a[1] = green; a[2] = blue; a[3] = alpha; }
        if (d != null) { d[0] = red; d[1] = green; d[2] = blue; d[3] = alpha; }
    }

    // ---- values for the vertices that follow

    public static void glColor3f(float r, float g, float b) { glColor4f(r, g, b, 1); }

    public static void glColor4f(float r, float g, float b, float a) {
        if (listing) { GL11.glColor4f(r, g, b, a); return; }
        if (begun) split |= r != red || g != green || b != blue || a != alpha;
        red = r;
        green = g;
        blue = b;
        alpha = a;
        if ((want[CAPS] & B_MATERIAL) != 0) material();
    }

    public static void glNormal3f(float x, float y, float z) {
        if (listing) { GL11.glNormal3f(x, y, z); return; }
        nx = x;
        ny = y;
        nz = z;
    }

    public static void glMultiTexCoord2f(int target, float u, float v) {
        int i = target - 33984;
        if (i == 0) { u0 = u; v0 = v; return; }
        lightU[i] = u;
        lightV[i] = v;
    }

    public static void glMultiTexCoord2fARB(int target, float u, float v) { glMultiTexCoord2f(target, u, v); }

    // ---- glBegin to glEnd: the game writes letters this way

    private static boolean begun, split;
    private static int beginMode, beginCount;
    private static int[] vertices = new int[6 * 256];
    private static final Layout LETTER = new Layout(6, 0, -1, 3, -1, -1, true), COLORED = new Layout(6, 0, 5, 3, -1, -1, true);

    public static void glBegin(int mode) {
        if (listing) { GL11.glBegin(mode); return; }
        begun = true;
        split = false;
        beginMode = mode;
        beginCount = 0;
    }

    public static void glTexCoord2f(float u, float v) {
        if (listing) { GL11.glTexCoord2f(u, v); return; }
        u0 = u;
        v0 = v;
    }

    public static void glVertex3f(float x, float y, float z) {
        if (listing) { GL11.glVertex3f(x, y, z); return; }
        int o = beginCount++ * 6;
        if (o + 6 > vertices.length) vertices = java.util.Arrays.copyOf(vertices, vertices.length * 2);
        int[] v = vertices;
        v[o] = Float.floatToRawIntBits(x);
        v[o + 1] = Float.floatToRawIntBits(y);
        v[o + 2] = Float.floatToRawIntBits(z);
        v[o + 3] = Float.floatToRawIntBits(u0);
        v[o + 4] = Float.floatToRawIntBits(v0);
        v[o + 5] = (int) (red * 255 + .5f) & 255 | ((int) (green * 255 + .5f) & 255) << 8 | ((int) (blue * 255 + .5f) & 255) << 16 | (int) (alpha * 255 + .5f) << 24;
    }

    public static void glEnd() {
        if (listing) { GL11.glEnd(); return; }
        begun = false;
        Layout f = split ? COLORED : LETTER;
        int[] v = vertices;
        if (beginMode == 5 && beginCount == 4) {
            // Keep the strip's diagonal and provoking vertices. A quad can pick a different mip level.
            Batcher.Batch b = Batcher.batch(4, 6);
            if (b != null) {
                Batcher.loose(5, v, 4, 6);
                Batcher.add(b, Batcher.out, 0, 6, f);
                return;
            }
        }
        ByteBuffer d = BufferUtils.createByteBuffer(beginCount * 24);
        d.asIntBuffer().put(v, 0, beginCount * 6);
        draw(beginMode, d, beginCount, f);
    }

    // ---- matrices

    /** Only the first texture unit's matrix is worked out here, so for the others a change means another state. */
    private static void moved() { if (mode == 5890 && unit != 0) touched = true; }

    public static void glMatrixMode(int m) {
        if (listing) { GL11.glMatrixMode(m); return; }
        mode = m;
        current = m == 5888 ? MODEL : m == 5889 ? PROJECTION : TEXTURE[unit];
    }

    public static void glLoadIdentity() {
        if (listing) { GL11.glLoadIdentity(); return; }
        current.identity();
        moved();
    }

    public static void glPushMatrix() { if (listing) GL11.glPushMatrix(); else current.push(); }

    public static void glPopMatrix() {
        if (listing) { GL11.glPopMatrix(); return; }
        current.pop();
        moved();
    }

    public static void glTranslatef(float x, float y, float z) {
        if (listing) { GL11.glTranslatef(x, y, z); return; }
        current.translate(x, y, z);
        moved();
    }

    public static void glScalef(float x, float y, float z) {
        if (listing) { GL11.glScalef(x, y, z); return; }
        current.scale(x, y, z);
        moved();
    }

    public static void glRotatef(float angle, float x, float y, float z) {
        if (listing) { GL11.glRotatef(angle, x, y, z); return; }
        current.rotate(angle, x, y, z);
        moved();
    }

    public static void glTranslated(double x, double y, double z) { glTranslatef((float) x, (float) y, (float) z); }
    public static void glScaled(double x, double y, double z) { glScalef((float) x, (float) y, (float) z); }

    public static void glMultMatrix(FloatBuffer m) {
        if (listing) { GL11.glMultMatrix(m); return; }
        int p = m.position();
        for (int i = 0; i < 16; i++) M[i] = m.get(p + i);
        current.multiply(M, 0);
        moved();
    }

    public static void glLoadMatrix(FloatBuffer m) {
        if (listing) { GL11.glLoadMatrix(m); return; }
        int p = m.position();
        for (int i = 0; i < 16; i++) current.m[current.p + i] = m.get(p + i);
        current.version++;
        moved();
    }

    public static void glOrtho(double left, double right, double bottom, double top, double near, double far) {
        Mat.ortho(M, left, right, bottom, top, near, far);
        current.multiply(M, 0);
        moved();
    }

    public static void gluPerspective(float fovy, float aspect, float near, float far) {
        if (!Mat.perspective(M, fovy, aspect, near, far)) return;
        current.multiply(M, 0);
        moved();
    }

    public static float glGetFloat(int name) { sync(); return GL11.glGetFloat(name); }

    public static void glGetFloat(int name, FloatBuffer to) {
        Mat m = name == 2982 ? MODEL : name == 2983 ? PROJECTION : name == 2984 ? TEXTURE[unit] : null;
        int p = to.position();
        if (m != null) for (int i = 0; i < 16; i++) to.put(p + i, m.m[m.p + i]);
        else if (name == 2816) { to.put(p, red); to.put(p + 1, green); to.put(p + 2, blue); to.put(p + 3, alpha); }
        else { sync(); GL11.glGetFloat(name, to); }
    }

    // ---- textures

    public static void glActiveTexture(int t) {
        unit = t - 33984;
        if (mode == 5890) current = TEXTURE[unit];
    }

    public static void glActiveTextureARB(int t) { glActiveTexture(t); }

    public static void glBindTexture(int target, int t) {
        if (target == 3553) { set(TEX + unit, t); return; }
        Batcher.flush();
        activeReal(unit);
        GL11.glBindTexture(target, t);
    }

    /** Before the bound texture changes: whatever still waits may want the old one. */
    private static void edit() {
        Batcher.flush();
        bindForEdit();
    }

    public static void glDeleteTextures(int t) {
        Batcher.flush();
        GL11.glDeleteTextures(t);
        for (int u = 0; u < UNITS; u++) {
            if (real[TEX + u] == t) real[TEX + u] = 0;
            if (want[TEX + u] == t) set(TEX + u, 0);
        }
        Filters.forget(t);
    }

    public static void glTexImage2D(int target, int level, int inner, int w, int h, int border, int format, int type, IntBuffer data) { edit(); GL11.glTexImage2D(target, level, inner, w, h, border, format, type, data); }
    public static void glTexImage2D(int target, int level, int inner, int w, int h, int border, int format, int type, ByteBuffer data) { edit(); GL11.glTexImage2D(target, level, inner, w, h, border, format, type, data); }
    public static void glTexSubImage2D(int target, int level, int x, int y, int w, int h, int format, int type, IntBuffer data) { edit(); GL11.glTexSubImage2D(target, level, x, y, w, h, format, type, data); }
    public static void glCopyTexSubImage2D(int target, int level, int x, int y, int fx, int fy, int w, int h) { edit(); GL11.glCopyTexSubImage2D(target, level, x, y, fx, fy, w, h); }
    public static void glGetTexImage(int target, int level, int format, int type, IntBuffer to) { edit(); GL11.glGetTexImage(target, level, format, type, to); }
    // The item renderer saves the current filter before changing it. The driver may still
    // have the filter of an earlier batch. Return the pending value of this particular texture.
    private static int filter(int target, int name) {
        if (target != 3553 || name != 10240 && name != 10241) return 0;
        int value = Filters.of(want[TEX + unit]);
        return name == 10240 ? value & 65535 : value >>> 16;
    }

    public static float glGetTexParameterf(int target, int name) {
        int f = filter(target, name);
        if (f != 0) return f;
        edit();
        return GL11.glGetTexParameterf(target, name);
    }

    public static int glGetTexParameteri(int target, int name) {
        int f = filter(target, name);
        if (f != 0) return f;
        edit();
        return GL11.glGetTexParameteri(target, name);
    }
    public static int glGetTexLevelParameteri(int target, int level, int name) { edit(); return GL11.glGetTexLevelParameteri(target, level, name); }

    public static void glTexParameteri(int target, int name, int v) {
        if (target == 3553) {
            int t = want[TEX + unit];
            if ((name == 10240 || name == 10241) && Filters.want(t, name, v)) { // items switch the filter of all blocks back and forth
                touched = true;
                return;
            }
            if (Filters.same(t, name, v)) return;
        }
        edit();
        GL11.glTexParameteri(target, name, v);
    }

    public static void glTexParameterf(int target, int name, float v) {
        if (name >= 10240 && name <= 10243) { glTexParameteri(target, name, (int) v); return; }
        edit();
        GL11.glTexParameterf(target, name, v);
    }

    public static void glTexEnvi(int target, int name, int v) {
        int s = target == 8960 ? envSlot(name) : -1;
        if (s < 0) { edit(); GL11.glTexEnvi(target, name, v); return; }
        env(s, s > 14 ? Float.floatToRawIntBits(v) : v);
    }

    public static void glTexEnvf(int target, int name, float v) {
        int s = target == 8960 ? envSlot(name) : -1;
        if (s < 0) { edit(); GL11.glTexEnvf(target, name, v); return; }
        env(s, s > 14 ? Float.floatToRawIntBits(v) : (int) v);
    }

    public static void glTexEnv(int target, int name, FloatBuffer v) {
        if (target != 8960 || name != 8705) { edit(); GL11.glTexEnv(target, name, v); return; }
        for (int i = 0; i < 4; i++) env(17 + i, Float.floatToRawIntBits(v.get(v.position() + i)));
    }

    private static void env(int slot, int v) {
        if (env[unit][slot] == v) return;
        env[unit][slot] = v;
        envTouched[unit] = touched = true;
    }

    public static void glTexGeni(int coord, int name, int v) { sync(); GL11.glTexGeni(coord, name, v); }
    /** Planes in the space of the eye are turned by the matrix of the model, so that one has to be there. */
    public static void glTexGen(int coord, int name, FloatBuffer v) { sync(); GL11.glTexGen(coord, name, v); }

    // ---- everything that really happens now

    public static void glClear(int mask) {
        Batcher.flush();
        applyMasks(want);
        GL11.glClear(mask);
    }

    public static void glClearColor(float r, float g, float b, float a) { GL11.glClearColor(r, g, b, a); }
    public static void glClearDepth(double d) { GL11.glClearDepth(d); }

    public static void glViewport(int x, int y, int w, int h) {
        int[] v = viewport;
        if (v[0] == x && v[1] == y && v[2] == w && v[3] == h) return;
        Batcher.flush();
        GL11.glViewport(v[0] = x, v[1] = y, v[2] = w, v[3] = h);
    }

    public static void glGetInteger(int name, IntBuffer to) {
        if (name == 2978 && viewport[2] != 0) { for (int i = 0; i < 4; i++) to.put(to.position() + i, viewport[i]); return; }
        sync();
        GL11.glGetInteger(name, to);
    }

    public static int glGetInteger(int name) {
        sync();
        return GL11.glGetInteger(name);
    }

    public static void glReadPixels(int x, int y, int w, int h, int format, int type, IntBuffer to) {
        Batcher.flush();
        GL11.glReadPixels(x, y, w, h, format, type, to);
    }

    public static void glEnableClientState(int s) { if (!listing) Batcher.flush(); GL11.glEnableClientState(s); }
    public static void glDisableClientState(int s) { GL11.glDisableClientState(s); }
    public static void glClientActiveTexture(int t) { if (!listing) Batcher.flush(); GL13.glClientActiveTexture(t); }
    public static void glClientActiveTextureARB(int t) { if (!listing) Batcher.flush(); ARBMultitexture.glClientActiveTextureARB(t); }
    public static void glVertexPointer(int size, int stride, FloatBuffer b) { if (!listing) Batcher.flush(); GL11.glVertexPointer(size, stride, b); }
    public static void glVertexPointer(int size, int type, int stride, ByteBuffer b) { if (!listing) Batcher.flush(); GL11.glVertexPointer(size, type, stride, b); }
    public static void glVertexPointer(int size, int type, int stride, long at) { if (!listing) Batcher.flush(); GL11.glVertexPointer(size, type, stride, at); }
    public static void glBindBuffer(int target, int b) { if (!listing) Batcher.flush(); GL15.glBindBuffer(target, b); }
    public static void glBindBufferARB(int target, int b) { if (!listing) Batcher.flush(); ARBVertexBufferObject.glBindBufferARB(target, b); }

    public static void glDrawArrays(int m, int first, int count) {
        if (!listing) sync();
        Batcher.direct++;
        GL11.glDrawArrays(m, first, count);
        forgetVertexValues();
    }

    public static void glCallList(int list) {
        if (!listing) sync();
        GL11.glCallList(list);
        forgetVertexValues();
    }

    public static void glCallLists(IntBuffer lists) {
        if (!listing) sync();
        GL11.glCallLists(lists);
        forgetVertexValues();
    }

    public static void glBeginQueryARB(int target, int id) { sync(); ARBOcclusionQuery.glBeginQueryARB(target, id); }
    public static void glEndQueryARB(int target) { Batcher.flush(); ARBOcclusionQuery.glEndQueryARB(target); }
    public static void glGetQueryObjectuARB(int id, int name, IntBuffer out) { Batcher.flush(); ARBOcclusionQuery.glGetQueryObjectuARB(id, name, out); }

    public static void glNewList(int list, int m) {
        sync();
        listing = true;
        GL11.glNewList(list, m);
    }

    public static void glEndList() {
        GL11.glEndList();
        listing = false;
        forgetVertexValues();
    }

    // Two places in the game save and restore all switches this way. The game's own notes do not know about it, and neither may ours pretend to:
    // what it believes to be set afterwards decides which calls it leaves out.
    private static final int[][] kept = new int[16][];
    private static int keeps;

    public static void glPushAttrib(int mask) {
        int[] k = new int[SLOTS + 34];
        System.arraycopy(want, 0, k, 0, SLOTS);
        k[SLOTS] = mask;
        k[SLOTS + 1] = materialFace;
        k[SLOTS + 2] = materialMode;
        for (int i = 0; i < 4; i++) {
            k[SLOTS + 3 + i] = Float.floatToRawIntBits(ambient[i]);
            k[SLOTS + 7 + i] = Float.floatToRawIntBits(materialAmbient[i]);
            k[SLOTS + 11 + i] = Float.floatToRawIntBits(materialDiffuse[i]);
        }
        if ((mask & ~8256) != 0) { sync(); GL11.glPushAttrib(mask); }
        if (keeps < 16) kept[keeps] = k;
        keeps++;
    }

    public static void glPopAttrib() {
        if (keeps == 0) return;
        if (--keeps >= 16) return;
        int[] k = kept[keeps];
        int mask = k[SLOTS];
        if ((mask & ~8256) != 0) {
            Batcher.flush();
            GL11.glPopAttrib();
            System.arraycopy(k, 0, want, 0, SLOTS);
            forgetAll();
        }
        if ((mask & 8192) != 0) { // the switches
            set(CAPS, k[CAPS]);
            set(TEX2D, k[TEX2D]);
        }
        if ((mask & 64) != 0) { // the lighting
            int bits = B_LIGHTING | B_MATERIAL | 255 * B_LIGHT0;
            set(CAPS, want[CAPS] & ~bits | k[CAPS] & bits);
            set(SHADE, k[SHADE]);
            materialFace = k[SLOTS + 1];
            materialMode = k[SLOTS + 2];
            for (int i = 0; i < 4; i++) {
                ambient[i] = Float.intBitsToFloat(k[SLOTS + 3 + i]);
                materialAmbient[i] = Float.intBitsToFloat(k[SLOTS + 7 + i]);
                materialDiffuse[i] = Float.intBitsToFloat(k[SLOTS + 11 + i]);
            }
        }
        touched = true;
    }

    // ---- framebuffers, programs, the window

    public static void glBindFramebuffer(int target, int f) { Batcher.flush(); GL30.glBindFramebuffer(target, f); }
    public static void glBindFramebufferEXT(int target, int f) { Batcher.flush(); EXTFramebufferObject.glBindFramebufferEXT(target, f); }
    public static void glFramebufferTexture2D(int a, int b, int c, int t, int level) { Batcher.flush(); GL30.glFramebufferTexture2D(a, b, c, t, level); }
    public static void glFramebufferTexture2DEXT(int a, int b, int c, int t, int level) { Batcher.flush(); EXTFramebufferObject.glFramebufferTexture2DEXT(a, b, c, t, level); }

    public static void glUseProgram(int p) {
        if (p == program) return;
        Batcher.flush();
        GL20.glUseProgram(program = p);
        touched = true; // with a program nothing is collected
    }

    public static void glUseProgramObjectARB(int p) {
        if (p == program) return;
        Batcher.flush();
        ARBShaderObjects.glUseProgramObjectARB(program = p);
        touched = true; // with a program nothing is collected
    }

    /** Display.update: the finished picture goes to the window. */
    public static void update() {
        Batcher.flush();
        Display.update();
    }
}
