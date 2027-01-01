package ee.vance.antimatter.gl;

import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.*;

import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * What OpenGL is set to ({@link #real}) and what the game wants it to be set to ({@link #want}). The game's calls only change the second;
 * {@link #apply} sends the difference when something is really drawn, and only the part that matters for that draw.
 */
final class State {
    // One slot per value. Floats are stored as their bits.
    static final int CAPS = 0, TEX2D = 1, ALPHA = 2, REF = 3, SRC = 4, DST = 5, SRCA = 6, DSTA = 7, EQUATION = 8, DFUNC = 9, DMASK = 10, CULL = 11, OFACTOR = 12, OUNITS = 13,
            LOGIC = 14, SHADE = 15, CMASK = 16, FMODE = 17, FDENSITY = 18, FSTART = 19, FEND = 20, FRED = 21, FGREEN = 22, FBLUE = 23, FDISTANCE = 24, LINE = 25, POLYGON = 26,
            TEX = 27, ENV = 35, TMAT = 43, PRIM = 51, FILTER = 52, SLOTS = 60;
    static final int UNITS = 8;

    // The switches of glEnable, one bit each.
    static final int B_ALPHA = 1, B_BLEND = 2, B_DEPTH = 4, B_FOG = 8, B_CULL = 16, B_OFFSET = 32, B_LOGIC = 64, B_LIGHTING = 128, B_MATERIAL = 256, B_NORMALIZE = 512, B_RESCALE = 1024,
            B_GEN = 2048, B_LIGHT0 = 1 << 15;
    /** The ones that still matter once positions, lighting and texture coordinates are worked out on the CPU. */
    static final int DRAWN = B_ALPHA | B_BLEND | B_DEPTH | B_FOG | B_CULL | B_OFFSET | B_LOGIC, GENS = B_GEN * 15;
    private static final int[] NAMES = {3008, 3042, 2929, 2912, 2884, 32823, 3058, 2896, 2903, 2977, 32826, 3168, 3169, 3170, 3171, 16384, 16385, 16386, 16387, 16388, 16389, 16390, 16391};

    static final int[] want = new int[SLOTS], real = new int[SLOTS];
    /** Set by every change a draw could notice. */
    static boolean touched = true;

    static final Mat MODEL = new Mat(64), PROJECTION = new Mat(16);
    static final Mat[] TEXTURE = new Mat[UNITS];
    /** The stack glMatrixMode chose, and the texture unit of glActiveTexture. */
    static Mat current = MODEL;
    static int mode = 5888, unit;
    private static int realMode = 5888, realUnit;
    private static final float[] realModel = new float[16], realProjection = new float[16];
    private static final float[][] realTexture = new float[UNITS][16];

    // glTexEnv of every unit: 0 mode, 1-2 combine, 3-8 sources, 9-14 operands, 15-16 scales, 17-20 constant color
    static final int[][] env = new int[UNITS][21];
    private static final int[][] realEnv = new int[UNITS][21];
    static final boolean[] envTouched = new boolean[UNITS];
    private static final java.util.HashMap<Env, Env> ENVS = new java.util.HashMap<Env, Env>();
    private static Env[] envById = new Env[16];
    private static float[][] matById = new float[16][];
    private static int mats = 1;
    private static final int[] matVersion = new int[UNITS];

    // Vertex values that stay the same until they are set again.
    static float red = 1, green = 1, blue = 1, alpha = 1, nx, ny, nz = 1, u0, v0;
    static final float[] lightU = new float[UNITS], lightV = new float[UNITS];
    private static final float[] realColor = {1, 1, 1, 1}, realNormal = {0, 0, 1}, realU = new float[UNITS], realV = new float[UNITS];

    // Lights: 0-3 ambient, 4-7 diffuse, 8-11 specular, 12-15 position in the space of the eye
    static final float[][] light = new float[8][16];
    private static final float[][] realLight = new float[8][16];
    static final float[] ambient = {.2f, .2f, .2f, 1}, materialAmbient = {.2f, .2f, .2f, 1}, materialDiffuse = {.8f, .8f, .8f, 1};
    private static final float[] realAmbient = ambient.clone(), realMaterialAmbient = materialAmbient.clone(), realMaterialDiffuse = materialDiffuse.clone();
    static int materialFace = 1032, materialMode = 5634;
    private static int realMaterialFace = 1032, realMaterialMode = 5634;
    static int lightVersion;

    static final int[] viewport = new int[4];
    /** Between glNewList and glEndList everything goes to OpenGL as it is. */
    static boolean listing;
    static int program;

    private static final FloatBuffer F16 = BufferUtils.createFloatBuffer(16), F4 = BufferUtils.createFloatBuffer(4);

    static {
        for (int i = 0; i < UNITS; i++) TEXTURE[i] = new Mat(4);
        defaults(want);
        defaults(real);
        Mat.identity(realModel, 0);
        Mat.identity(realProjection, 0);
        for (int i = 0; i < UNITS; i++) {
            Mat.identity(realTexture[i], 0);
            int[] e = {8448, 8448, 8448, 5890, 34168, 34166, 5890, 34168, 34166, 768, 768, 770, 770, 770, 770, Float.floatToRawIntBits(1), Float.floatToRawIntBits(1), 0, 0, 0, 0};
            System.arraycopy(e, 0, env[i], 0, 21);
            System.arraycopy(e, 0, realEnv[i], 0, 21);
        }
        Env plain = new Env(new int[]{8448, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        ENVS.put(plain, plain);
        envById[0] = plain;
        matById[0] = realTexture[0].clone();
        float[] white = {1, 1, 1, 1};
        for (int i = 0; i < 8; i++) {
            light[i][3] = 1;
            light[i][14] = 1;
            if (i == 0) {
                System.arraycopy(white, 0, light[i], 4, 4);
                System.arraycopy(white, 0, light[i], 8, 4);
            } else {
                light[i][7] = light[i][11] = 1;
            }
            System.arraycopy(light[i], 0, realLight[i], 0, 16);
        }
    }

    private State() {
    }

    /** A new OpenGL context is set up like this. */
    private static void defaults(int[] s) {
        s[ALPHA] = 519;
        s[SRC] = s[SRCA] = 1;
        s[EQUATION] = 32774;
        s[DFUNC] = 513;
        s[DMASK] = 1;
        s[CULL] = 1029;
        s[LOGIC] = 5379;
        s[SHADE] = 7425;
        s[CMASK] = 15;
        s[FMODE] = 2048;
        s[FDENSITY] = s[FEND] = s[LINE] = Float.floatToRawIntBits(1);
        s[FDISTANCE] = 34140;
        s[POLYGON] = 6914;
        s[PRIM] = 7;
    }

    /** The bit of a switch, 0 for one that is not kept here. */
    static int bit(int name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i] == name) return 1 << i;
        return 0;
    }

    static void set(int slot, int v) {
        if (want[slot] == v) return;
        want[slot] = v;
        touched = true;
    }

    static void set(int slot, float v) { set(slot, Float.floatToRawIntBits(v)); }

    // ---- texture environments and matrices get small numbers, so states can be compared quickly

    private static final class Env {
        final int[] v;
        int id;
        Env(int[] v) { this.v = v; }
        @Override public int hashCode() { return Arrays.hashCode(v); }
        @Override public boolean equals(Object o) { return o instanceof Env && Arrays.equals(((Env) o).v, v); }
    }

    /** The number of what glTexEnv says for a unit, without the values that make no difference. */
    static int envId(int u) {
        if (!envTouched[u]) return want[ENV + u];
        envTouched[u] = false;
        int[] e = env[u], n = new int[21];
        n[0] = e[0];
        boolean color = e[0] == 3042;
        if (e[0] == 34160) {
            for (int a = 0; a < 2; a++) {
                int f = n[1 + a] = e[1 + a], args = f == 7681 ? 1 : f == 34165 ? 3 : 2;
                for (int i = 0; i < args; i++) {
                    int s = n[3 + a * 3 + i] = e[3 + a * 3 + i];
                    n[9 + a * 3 + i] = e[9 + a * 3 + i];
                    color |= s == 34166;
                }
                n[15 + a] = e[15 + a];
            }
        }
        if (color) System.arraycopy(e, 17, n, 17, 4);
        Env k = new Env(n), x = ENVS.get(k);
        if (x == null) {
            x = k;
            x.id = ENVS.size();
            ENVS.put(x, x);
            if (x.id >= envById.length) envById = Arrays.copyOf(envById, x.id * 2);
            envById[x.id] = x;
        }
        want[ENV + u] = x.id;
        return x.id;
    }

    static int matId(int u) {
        Mat t = TEXTURE[u];
        if (matVersion[u] == t.version) return want[TMAT + u];
        matVersion[u] = t.version;
        int i = 0;
        while (i < mats && !Mat.same(matById[i], 0, t.m, t.p)) i++;
        if (i == mats) {
            if (mats == matById.length) matById = Arrays.copyOf(matById, mats * 2);
            matById[mats++] = Arrays.copyOfRange(t.m, t.p, t.p + 16);
        }
        return want[TMAT + u] = i;
    }

    /** Starts the numbers over (only while nothing waits to be drawn). True when that was needed. */
    static boolean tidy() {
        if (mats < 256 && ENVS.size() < 1024) return false;
        mats = 1;
        ENVS.clear();
        ENVS.put(envById[0], envById[0]);
        Arrays.fill(envTouched, true);
        for (int u = 0; u < UNITS; u++) {
            matVersion[u] = TEXTURE[u].version - 1;
            real[ENV + u] = real[TMAT + u] = -1;
        }
        touched = true;
        return true;
    }

    // ---- sending

    static void activeReal(int u) {
        if (realUnit == u) return;
        realUnit = u;
        GL13.glActiveTexture(33984 + u);
    }

    private static void modeReal(int m) {
        if (realMode == m) return;
        realMode = m;
        GL11.glMatrixMode(m);
    }

    private static void load(int m, float[] from, int p, float[] real) {
        if (Mat.same(from, p, real, 0)) return;
        System.arraycopy(from, p, real, 0, 16);
        modeReal(m);
        F16.clear();
        F16.put(from, p, 16).flip();
        GL11.glLoadMatrix(F16);
    }

    // Forge draws its loading screen directly into the context and leaves its own translation behind.
    static void restoreMatrices() {
        realMode = -1;
        realProjection[0] = realModel[0] = Float.NaN;
        loadProjection(PROJECTION.m, PROJECTION.p);
        loadModel(MODEL.m, MODEL.p);
        modeReal(mode);
    }

    static void loadModel(float[] m, int p) { load(5888, m, p, realModel); }
    static void loadProjection(float[] m, int p) { load(5889, m, p, realProjection); }

    static void bindReal(int u, int texture) {
        if (real[TEX + u] == texture) return;
        activeReal(u);
        GL11.glBindTexture(3553, texture);
        real[TEX + u] = texture;
    }

    /** For calls that work on the texture bound right now. */
    static void bindForEdit() {
        activeReal(unit);
        bindReal(unit, want[TEX + unit]);
    }

    private static float f(int bits) { return Float.intBitsToFloat(bits); }

    /** Brings OpenGL to the state k. What k switches off is left as it is. */
    static void apply(int[] k) {
        int[] r = real;
        int caps = k[CAPS], diff = caps ^ r[CAPS];
        r[CAPS] = caps;
        while (diff != 0) {
            int b = Integer.numberOfTrailingZeros(diff);
            diff &= diff - 1;
            if (b >= 11 && b < 15) activeReal(0); // glTexGen belongs to the first unit
            if ((caps >> b & 1) != 0) GL11.glEnable(NAMES[b]); else GL11.glDisable(NAMES[b]);
        }
        int units = k[TEX2D];
        for (int d = units ^ r[TEX2D]; d != 0; d &= d - 1) {
            int u = Integer.numberOfTrailingZeros(d);
            activeReal(u);
            if ((units >> u & 1) != 0) GL11.glEnable(3553); else GL11.glDisable(3553);
        }
        r[TEX2D] = units;
        for (int d = program != 0 ? 255 : units; d != 0; d &= d - 1) {
            int u = Integer.numberOfTrailingZeros(d);
            bindReal(u, k[TEX + u]);
            if (k[FILTER + u] != 0) Filters.send(u, k[TEX + u], k[FILTER + u]);
            if (r[ENV + u] != k[ENV + u]) {
                sendEnv(u, envById[k[ENV + u]].v);
                r[ENV + u] = k[ENV + u];
            }
            if (r[TMAT + u] != k[TMAT + u]) {
                activeReal(u);
                load(5890, matById[k[TMAT + u]], 0, realTexture[u]);
                r[TMAT + u] = k[TMAT + u];
            }
        }
        if ((caps & B_ALPHA) != 0 && (r[ALPHA] != k[ALPHA] || r[REF] != k[REF])) GL11.glAlphaFunc(r[ALPHA] = k[ALPHA], f(r[REF] = k[REF]));
        if ((caps & B_BLEND) != 0) {
            if (r[SRC] != k[SRC] || r[DST] != k[DST] || r[SRCA] != k[SRCA] || r[DSTA] != k[DSTA]) blend(r[SRC] = k[SRC], r[DST] = k[DST], r[SRCA] = k[SRCA], r[DSTA] = k[DSTA]);
            if (r[EQUATION] != k[EQUATION]) GL14.glBlendEquation(r[EQUATION] = k[EQUATION]);
        }
        if ((caps & B_DEPTH) != 0 && r[DFUNC] != k[DFUNC]) GL11.glDepthFunc(r[DFUNC] = k[DFUNC]);
        applyMasks(k);
        if ((caps & B_CULL) != 0 && r[CULL] != k[CULL]) GL11.glCullFace(r[CULL] = k[CULL]);
        if ((caps & B_OFFSET) != 0 && (r[OFACTOR] != k[OFACTOR] || r[OUNITS] != k[OUNITS])) GL11.glPolygonOffset(f(r[OFACTOR] = k[OFACTOR]), f(r[OUNITS] = k[OUNITS]));
        if ((caps & B_LOGIC) != 0 && r[LOGIC] != k[LOGIC]) GL11.glLogicOp(r[LOGIC] = k[LOGIC]);
        if (r[SHADE] != k[SHADE]) GL11.glShadeModel(r[SHADE] = k[SHADE]);
        if (r[POLYGON] != k[POLYGON]) GL11.glPolygonMode(1032, r[POLYGON] = k[POLYGON]);
        if (r[LINE] != k[LINE] && k[PRIM] == 1) GL11.glLineWidth(f(r[LINE] = k[LINE]));
        if ((caps & B_FOG) != 0) {
            if (r[FMODE] != k[FMODE]) GL11.glFogi(2917, r[FMODE] = k[FMODE]);
            if (k[FMODE] == 9729) {
                if (r[FSTART] != k[FSTART]) GL11.glFogf(2915, f(r[FSTART] = k[FSTART]));
                if (r[FEND] != k[FEND]) GL11.glFogf(2916, f(r[FEND] = k[FEND]));
            } else if (r[FDENSITY] != k[FDENSITY]) {
                GL11.glFogf(2914, f(r[FDENSITY] = k[FDENSITY]));
            }
            if (r[FDISTANCE] != k[FDISTANCE]) GL11.glFogi(34138, r[FDISTANCE] = k[FDISTANCE]);
            if (r[FRED] != k[FRED] || r[FGREEN] != k[FGREEN] || r[FBLUE] != k[FBLUE]) {
                F4.clear();
                F4.put(f(r[FRED] = k[FRED])).put(f(r[FGREEN] = k[FGREEN])).put(f(r[FBLUE] = k[FBLUE])).put(1).flip();
                GL11.glFog(2918, F4);
            }
        }
    }

    static void applyMasks(int[] k) {
        if (real[DMASK] != k[DMASK]) GL11.glDepthMask((real[DMASK] = k[DMASK]) != 0);
        int c = k[CMASK];
        if (real[CMASK] != c) {
            real[CMASK] = c;
            GL11.glColorMask((c & 1) != 0, (c & 2) != 0, (c & 4) != 0, (c & 8) != 0);
        }
    }

    static boolean blendSeparate;

    private static void blend(int a, int b, int c, int d) {
        if (a == c && b == d) GL11.glBlendFunc(a, b);
        else if (blendSeparate) GL14.glBlendFuncSeparate(a, b, c, d);
        else if (GLContext.getCapabilities().GL_EXT_blend_func_separate) EXTBlendFuncSeparate.glBlendFuncSeparateEXT(a, b, c, d);
        else GL11.glBlendFunc(a, b);
    }

    private static final int[] ENV_NAMES = {8704, 34161, 34162, 34176, 34177, 34178, 34184, 34185, 34186, 34192, 34193, 34194, 34200, 34201, 34202, 34163, 3356};

    /** Where glTexEnv keeps a value, -1 for one that is not kept here. */
    static int envSlot(int name) {
        for (int i = 0; i < ENV_NAMES.length; i++) if (ENV_NAMES[i] == name) return i;
        return -1;
    }

    private static void sendEnv(int u, int[] v) {
        int[] r = realEnv[u];
        activeReal(u);
        for (int i = 0; i < 17; i++) {
            if (v[i] == 0 || r[i] == v[i]) continue;
            r[i] = v[i];
            if (i < 15) GL11.glTexEnvi(8960, ENV_NAMES[i], v[i]); else GL11.glTexEnvf(8960, ENV_NAMES[i], f(v[i]));
        }
        boolean color = v[0] == 3042;
        for (int i = 3; i < 9; i++) color |= v[i] == 34166;
        if (!color || r[17] == v[17] && r[18] == v[18] && r[19] == v[19] && r[20] == v[20]) return;
        System.arraycopy(v, 17, r, 17, 4);
        F4.clear();
        F4.put(f(v[17])).put(f(v[18])).put(f(v[19])).put(f(v[20])).flip();
        GL11.glTexEnv(8960, 8705, F4);
    }

    // ---- everything, for a draw that OpenGL transforms and lights itself

    static void applyAll() {
        for (int d = program != 0 ? 255 : want[TEX2D]; d != 0; d &= d - 1) {
            int u = Integer.numberOfTrailingZeros(d);
            envId(u);
            matId(u);
            want[FILTER + u] = Filters.of(want[TEX + u]);
        }
        apply(want);
        if (real[LINE] != want[LINE]) GL11.glLineWidth(f(real[LINE] = want[LINE]));
        if ((want[CAPS] & B_LIGHTING) != 0) applyLights();
        loadProjection(PROJECTION.m, PROJECTION.p);
        loadModel(MODEL.m, MODEL.p);
        if (red != realColor[0] || green != realColor[1] || blue != realColor[2] || alpha != realColor[3]) GL11.glColor4f(realColor[0] = red, realColor[1] = green, realColor[2] = blue, realColor[3] = alpha);
        if (nx != realNormal[0] || ny != realNormal[1] || nz != realNormal[2]) GL11.glNormal3f(realNormal[0] = nx, realNormal[1] = ny, realNormal[2] = nz);
        for (int u = 1; u < 3; u++) if (lightU[u] != realU[u] || lightV[u] != realV[u]) GL13.glMultiTexCoord2f(33984 + u, realU[u] = lightU[u], realV[u] = lightV[u]);
    }

    private static final float[] IDENTITY = {1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0, 1};

    static void identityModel() { loadModel(IDENTITY, 0); }

    private static FloatBuffer four(float[] v, int at) {
        F4.clear();
        F4.put(v, at, 4).flip();
        return F4;
    }

    private static boolean differs(float[] a, float[] b, int at) { return a[at] != b[at] || a[at + 1] != b[at + 1] || a[at + 2] != b[at + 2] || a[at + 3] != b[at + 3]; }

    private static void applyLights() {
        for (int d = want[CAPS] >> 15 & 255; d != 0; d &= d - 1) {
            int i = Integer.numberOfTrailingZeros(d);
            float[] w = light[i], r = realLight[i];
            for (int part = 0; part < 4; part++) {
                if (!differs(w, r, part * 4)) continue;
                System.arraycopy(w, part * 4, r, part * 4, 4);
                if (part == 3) identityModel(); // the place is already in the space of the eye
                GL11.glLight(16384 + i, 4608 + part, four(w, part * 4));
            }
        }
        if (differs(ambient, realAmbient, 0)) {
            System.arraycopy(ambient, 0, realAmbient, 0, 4);
            GL11.glLightModel(2899, four(ambient, 0));
        }
        if (materialFace != realMaterialFace || materialMode != realMaterialMode) GL11.glColorMaterial(realMaterialFace = materialFace, realMaterialMode = materialMode);
        if ((want[CAPS] & B_MATERIAL) == 0) {
            if (differs(materialAmbient, realMaterialAmbient, 0)) GL11.glMaterial(1032, 4608, four(materialAmbient, 0));
            if (differs(materialDiffuse, realMaterialDiffuse, 0)) GL11.glMaterial(1032, 4609, four(materialDiffuse, 0));
            System.arraycopy(materialAmbient, 0, realMaterialAmbient, 0, 4);
            System.arraycopy(materialDiffuse, 0, realMaterialDiffuse, 0, 4);
        } else {
            realMaterialAmbient[0] = realMaterialDiffuse[0] = Float.NaN; // follows the color from now on
        }
    }

    /** After a draw with colors, normals or light in its vertices nobody knows what the single values are. */
    static void forgetVertexValues() {
        realColor[0] = realNormal[0] = realU[1] = realU[2] = Float.NaN;
    }

    /** After somebody changed OpenGL behind our back: everything is sent again. */
    static void forgetAll() {
        Arrays.fill(real, Integer.MIN_VALUE + 1);
        for (int b = 0; b < NAMES.length; b++) if ((want[CAPS] >> b & 1) != 0) GL11.glEnable(NAMES[b]); else GL11.glDisable(NAMES[b]);
        real[CAPS] = want[CAPS];
        realUnit = -1;
        for (int u = 0; u < 4; u++) {
            activeReal(u);
            if ((want[TEX2D] >> u & 1) != 0) GL11.glEnable(3553); else GL11.glDisable(3553);
            Arrays.fill(realEnv[u], Integer.MIN_VALUE + 1);
            realTexture[u][0] = Float.NaN;
        }
        real[TEX2D] = want[TEX2D];
        realMode = 0;
        realModel[0] = realProjection[0] = realAmbient[0] = realMaterialAmbient[0] = realMaterialDiffuse[0] = Float.NaN;
        for (float[] l : realLight) Arrays.fill(l, Float.NaN);
        realMaterialFace = 0;
        forgetVertexValues();
        touched = true;
    }
}
