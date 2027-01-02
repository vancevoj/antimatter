package rip.antimatter.gl;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Mem;
import org.lwjgl.opengl.*;

import java.util.*;

import static rip.antimatter.gl.State.*;

/**
 * Collects small draws and sends them together. Positions, normals, lighting and texture movement are worked out here, so draws that
 * only differ in those fit into one. The picture stays the same: draws keep their order, except solid ones inside an
 * {@link GL#object object}, where the depth test makes the order between objects meaningless.
 */
final class Batcher {
    /** Ints per vertex: position 3, color 4 (floats), texture 2, light 1. */
    static final int V = 10;
    private static final int LINES = 1;

    /** Everything OpenGL has to be set to for a draw, once per combination. */
    static final class Pipe {
        final int[] k;
        private final int hash;
        /** The batches of this kind in the current group, by their place inside the object. */
        final Batch[] at = new Batch[PLACES];
        Pipe(int[] k, int hash) { this.k = k; this.hash = hash; }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object o) { return o instanceof Pipe && Arrays.equals(((Pipe) o).k, k); }
    }

    static final int PLACES = 16;

    static final class Batch {
        Pipe pipe;
        int[] v;
        int n, place, group;
        boolean loose;
    }

    static final VertexPool VERTICES = new VertexPool();
    private static final HashMap<Pipe, Pipe> PIPES = new HashMap<Pipe, Pipe>();
    private static int[] key = new int[SLOTS];
    private static Pipe last;
    private static boolean lastSolid;

    private static final ArrayList<Batch> ORDER = new ArrayList<Batch>(), POOL = new ArrayList<Batch>();
    private static int group = 1, groupStart, solids, pending;
    /** Whether something blended was drawn in this group that solid draws may not overtake. */
    private static boolean closed;

    // the object that is being drawn
    static int depth, place;
    private static Pipe placePipe;
    /** Said by the drawing code: flat things on top of something solid, whose order does not matter. */
    static int decal;
    /** Said by the drawing code: blending is on, but every pixel is solid or empty. */
    static int solid;

    private static final float[] projection = new float[16];
    private static int projectionVersion = -1;
    private static final Stream STREAM = new Stream();

    static long batches, draws, vertices, direct;

    private Batcher() {
    }

    static boolean waiting() { return pending != 0; }

    static void object(boolean begin) {
        if (begin) {
            if (depth++ == 0) {
                place = 0;
                placePipe = null;
            }
        } else if (depth > 0) {
            depth--;
        }
    }

    /** The current state as a pipe, or null when OpenGL has to do this draw itself. */
    private static Pipe pipe(int prim) {
        boolean s = solid > 0;
        if (!touched && last != null && last.k[PRIM] == prim && lastSolid == s) return last;
        int[] w = want, k = key;
        int caps = w[CAPS], units = w[TEX2D];
        if ((caps & GENS) != 0 || (units & ~7) != 0 || w[POLYGON] != 6914 || program != 0) return null;
        caps &= DRAWN;
        if (s && (caps & B_ALPHA) != 0 && w[DFUNC] != 514) caps &= ~B_BLEND; // the shine of enchanted items is drawn where the depth is equal, and blended
        Arrays.fill(k, 0);
        k[CAPS] = caps;
        k[TEX2D] = units;
        if ((caps & B_ALPHA) != 0) { k[ALPHA] = w[ALPHA]; k[REF] = w[REF]; }
        if ((caps & B_BLEND) != 0) for (int i = SRC; i <= EQUATION; i++) k[i] = w[i];
        if ((caps & B_DEPTH) != 0) k[DFUNC] = w[DFUNC];
        k[DMASK] = w[DMASK];
        k[CMASK] = w[CMASK];
        if ((caps & B_CULL) != 0) k[CULL] = w[CULL];
        if ((caps & B_OFFSET) != 0) { k[OFACTOR] = w[OFACTOR]; k[OUNITS] = w[OUNITS]; }
        if ((caps & B_LOGIC) != 0) k[LOGIC] = w[LOGIC];
        k[SHADE] = w[SHADE];
        k[POLYGON] = 6914;
        if (prim == LINES) k[LINE] = w[LINE];
        if ((caps & B_FOG) != 0) {
            k[FMODE] = w[FMODE];
            if (w[FMODE] == 9729) { k[FSTART] = w[FSTART]; k[FEND] = w[FEND]; } else k[FDENSITY] = w[FDENSITY];
            k[FDISTANCE] = w[FDISTANCE];
            k[FRED] = w[FRED];
            k[FGREEN] = w[FGREEN];
            k[FBLUE] = w[FBLUE];
        }
        for (int u = 0; u < 3; u++) if ((units >> u & 1) != 0) {
            k[TEX + u] = w[TEX + u];
            k[ENV + u] = envId(u);
            k[FILTER + u] = Filters.of(w[TEX + u]);
            if (u > 0) k[TMAT + u] = matId(u); // of the first unit it is worked out here
        }
        k[PRIM] = prim;
        touched = false;
        lastSolid = s;
        if (last != null && Arrays.equals(last.k, k)) return last;
        int h = Arrays.hashCode(k);
        Pipe look = new Pipe(k, h), p = PIPES.get(look);
        if (p == null) {
            PIPES.put(look, p = look);
            key = new int[SLOTS];
        }
        return last = p;
    }

    private static boolean affine(float[] m, int p) { return m[p + 3] == 0 && m[p + 7] == 0 && m[p + 11] == 0 && m[p + 15] == 1; }

    /** Finds the batch a draw of this kind belongs to and makes room for so many vertices. Null: draw it directly. */
    static Batch batch(int prim, int count) {
        if (listing || !Feature.RENDER_CORE.on() || !Feature.BATCH.on() || !affine(MODEL.m, MODEL.p) || !affine(TEXTURE[0].m, TEXTURE[0].p)) return null;
        if (Tags.run && !Tags.active) { next(); Tags.run=false; }
        if (PROJECTION.version != projectionVersion) { // before the pipe is looked up: a flush may start the numbers in it over
            if (pending != 0 && !Mat.same(projection, 0, PROJECTION.m, PROJECTION.p)) flush();
            System.arraycopy(PROJECTION.m, PROJECTION.p, projection, 0, 16);
            projectionVersion = PROJECTION.version;
        }
        Pipe p = pipe(prim);
        if (p == null) return null;
        int[] k = p.k;
        int caps = k[CAPS];
        Batch b = null;
        boolean on = depth > 0, free = on && decal == 0 && (caps & (B_BLEND | B_DEPTH | B_LOGIC)) == B_DEPTH && (k[DFUNC] == 515 || k[DFUNC] == 513) && k[DMASK] == 1 && k[CMASK] == 15 && prim != LINES;
        if (free) {
            if (placePipe != null && placePipe != p && ++place == PLACES) {
                place = 0;
                closed = true; // more layers than places: the rest of this object starts a new group
            }
            placePipe = p;
            if (closed) next();
            b = p.at[place];
            if (b == null || b.group != group) {
                b = take(p, true);
                b.place = place;
                p.at[place] = b;
                ORDER.add(groupStart + solids++, b);
            }
        } else {
            // Equal depth does not identify a unique surface. An overlapping item can
            // replace the first one at the same depth and must also cover its glint.
            boolean loose = on && decal > 0 && (k[DMASK] == 0 || decal > 1);
            for (int i = ORDER.size() - 1, end = groupStart + solids; i >= end; i--) {
                Batch x = ORDER.get(i);
                if (x.pipe == p && x.loose == loose) { b = x; break; }
                if (!loose || !x.loose) break;
            }
            if (b == null) {
                b = take(p, loose);
                ORDER.add(b);
                closed |= !loose;
            }
        }
        int need = b.n + count * V;
        if (b.v == null || need > b.v.length) {
            if (b.n!=0) Crowd.finish();
            b.v = VERTICES.grow(b.v, b.n, need);
        }
        pending += count;
        full = pending > 400000;
        return b;
    }

    private static boolean full;

    private static Batch take(Pipe p, boolean loose) {
        Batch b = POOL.isEmpty() ? new Batch() : POOL.remove(POOL.size() - 1);
        b.pipe = p;
        b.n = 0;
        b.loose = loose;
        b.group = group;
        batches++;
        return b;
    }

    /** Solid draws from here on come after everything collected so far. */
    static void next() {
        group++;
        groupStart = ORDER.size();
        solids = 0;
        closed = false;
    }

    /** After the vertices are in: a very long queue goes out early. */
    static void added() {
        if (!full) return;
        full = false;
        flush();
    }

    /** Draws everything that waits. */
    static void flush() {
        if (pending == 0) return;
        Crowd.finish();
        Tags.run=false;
        int total = 0, size = ORDER.size();
        for (int i = 0; i < size; i++) total += ORDER.get(i).n;
        pending = 0;
        if (total != 0) {
            long to = STREAM.begin(total * 4);
            boolean copy = to == 0;
            if (copy) to = Mem.address(STREAM.scratch);
            // inside a group: first what lies lowest in every object
            for (int from = 0; from < size; ) {
                Batch f = ORDER.get(from);
                int end = from;
                while (end < size && ORDER.get(end).group == f.group) end++;
                int solid = from;
                while (solid < end && free(ORDER.get(solid))) solid++;
                if (solid - from > 1) Collections.sort(ORDER.subList(from, solid), PLACE);
                from = end;
            }
            long at = to;
            for (int i = 0; i < size; i++) {
                Batch b = ORDER.get(i);
                Mem.copy(b.v, 0, at, b.n);
                at += b.n * 4L;
            }
            STREAM.end(total * 4);
            identityModel();
            loadProjection(projection, 0);
            int base = STREAM.start;
            GL11.glVertexPointer(3, 5126, V * 4, (long) base);
            GL11.glColorPointer(4, 5126, V * 4, base + 12L);
            GL11.glTexCoordPointer(2, 5126, V * 4, base + 28L);
            GL13.glClientActiveTexture(33985);
            GL11.glTexCoordPointer(2, 5122, V * 4, base + 36L);
            GL11.glEnableClientState(32888);
            GL13.glClientActiveTexture(33984);
            GL11.glEnableClientState(32888);
            GL11.glEnableClientState(32884);
            GL11.glEnableClientState(32886);
            int first = 0;
            for (int i = 0; i < size; i++) {
                Batch b = ORDER.get(i);
                int c = b.n / V;
                if (c != 0) {
                    apply(b.pipe.k);
                    GL11.glDrawArrays(b.pipe.k[PRIM], first, c);
                    first += c;
                    draws++;
                }
            }
            vertices += first;
            GL11.glDisableClientState(32886);
            GL11.glDisableClientState(32884);
            GL11.glDisableClientState(32888);
            GL13.glClientActiveTexture(33985);
            GL11.glDisableClientState(32888);
            GL13.glClientActiveTexture(33984);
            GL15.glBindBuffer(34962, 0);
            forgetVertexValues();
        }
        for (int i = 0; i < size; i++) {
            Batch b = ORDER.get(i);
            b.pipe.at[b.place] = null;
            b.place = 0;
            b.pipe = null;
            VERTICES.release(b.v);
            b.v = null;
            if (POOL.size() < 4096) POOL.add(b);
        }
        ORDER.clear();
        next();
        if (PIPES.size() > 2048 | tidy()) {
            PIPES.clear();
            last = placePipe = null;
            touched = true;
        }
    }

    private static boolean free(Batch b) { return b.loose && (b.pipe.k[CAPS] & B_BLEND) == 0 && b.pipe.k[DMASK] == 1; }

    private static final Comparator<Batch> PLACE = new Comparator<Batch>() {
        @Override public int compare(Batch a, Batch b) { return a.place - b.place; }
    };

    // ---- vertices

    private static final float[] N = new float[9];
    private static int normalsOf = -1;
    private static float rescale;
    /** What light does to a surface: color = material * (ambient + diffuse). Red, green, blue each. */
    static float shadeA0, shadeA1, shadeA2, shadeD0, shadeD1, shadeD2;

    static float[] normals() {
        if (normalsOf != MODEL.version) {
            normalsOf = MODEL.version;
            rescale = Mat.normals(MODEL.m, MODEL.p, N);
        }
        return N;
    }

    static float rescale() { return rescale; }

    /** NVIDIA and others may take GL_RESCALE_NORMAL as "make it one long", which the rules allow; it only differs for squashed models. */
    static boolean rescaleIsNormalize;

    /** Lights one direction (in the space of the model that n belongs to, with its factor f). */
    static void shade(float[] n, float f, float x, float y, float z) {
        float a = x * n[0] + y * n[3] + z * n[6], b = x * n[1] + y * n[4] + z * n[7], c = x * n[2] + y * n[5] + z * n[8];
        int caps = want[CAPS];
        if ((caps & B_NORMALIZE) != 0 || rescaleIsNormalize && (caps & B_RESCALE) != 0) {
            float l = a * a + b * b + c * c;
            f = l > 0 ? 1 / (float) Math.sqrt(l) : 0;
        } else if ((caps & B_RESCALE) == 0) {
            f = 1;
        }
        a *= f;
        b *= f;
        c *= f;
        shadeA0 = ambient[0];
        shadeA1 = ambient[1];
        shadeA2 = ambient[2];
        shadeD0 = shadeD1 = shadeD2 = 0;
        for (int d = caps >> 15 & 255; d != 0; d &= d - 1) {
            float[] l = light[Integer.numberOfTrailingZeros(d)];
            shadeA0 += l[0];
            shadeA1 += l[1];
            shadeA2 += l[2];
            float px = l[12], py = l[13], pz = l[14], dot = a * px + b * py + c * pz;
            if (dot <= 0) continue;
            float s = px * px + py * py + pz * pz;
            if (s < .99999f || s > 1.00001f) dot /= (float) Math.sqrt(s);
            shadeD0 += l[4] * dot;
            shadeD1 += l[5] * dot;
            shadeD2 += l[6] * dot;
        }
    }

    /** Keep the fixed function color precision through the draw. */
    static int cr, cg, cb, ca;

    /** The current color, lit the way {@link #shade} said when lighting is on. */
    static void color(boolean lit, float r, float g, float b, float a) {
        if (lit) {
            float ar = r, ag = g, ab = b, dr = r, dg = g, db = b, da = a;
            if ((want[CAPS] & B_MATERIAL) == 0 || materialMode != 5634) {
                boolean on = (want[CAPS] & B_MATERIAL) != 0;
                if (!on || materialMode != 4608) { ar = materialAmbient[0]; ag = materialAmbient[1]; ab = materialAmbient[2]; }
                if (!on || materialMode != 4609) { dr = materialDiffuse[0]; dg = materialDiffuse[1]; db = materialDiffuse[2]; da = materialDiffuse[3]; }
            }
            r = ar * shadeA0 + dr * shadeD0;
            g = ag * shadeA1 + dg * shadeD1;
            b = ab * shadeA2 + db * shadeD2;
            a = da;
        }
        cr = Float.floatToRawIntBits(r);
        cg = Float.floatToRawIntBits(g);
        cb = Float.floatToRawIntBits(b);
        ca = Float.floatToRawIntBits(a);
    }

    /** glMultiTexCoord for the light as two shorts. Values beyond the texture only have to stay beyond it. */
    static int light() {
        if ((want[TEX2D] & 2) == 0) return 0;
        float u = lightU[1], v = lightV[1];
        return (u > 32767 ? 32767 : (int) u) & 65535 | (v > 32767 ? 32767 : (int) v) << 16;
    }

    /** Copies vertices of any known layout into a batch. */
    static void add(Batch b, int[] s, int from, int count, Layout f) {
        float[] m = MODEL.m;
        int p = MODEL.p, o = b.n, size = f.size, stop = from + count * size;
        int[] v = b.v;
        float m0 = m[p], m1 = m[p + 1], m2 = m[p + 2], m4 = m[p + 4], m5 = m[p + 5], m6 = m[p + 6], m8 = m[p + 8], m9 = m[p + 9], m10 = m[p + 10], m12 = m[p + 12], m13 = m[p + 13], m14 = m[p + 14];
        boolean lit = (want[CAPS] & B_LIGHTING) != 0, moved = !TEXTURE[0].isIdentity(), fixed = f.color < 0;
        float[] t = TEXTURE[0].m, n = null;
        int q = TEXTURE[0].p, light = light(), normal = 0, rgba = 0;
        boolean fresh = true, useLight = f.light >= 0 && (want[TEX2D] & 2) != 0;
        if (lit) {
            n = normals();
            if (f.normal < 0) shade(n, rescale, nx, ny, nz);
        }
        for (int i = from; i < stop; i += size) {
            float x = Float.intBitsToFloat(s[i + f.position]), y = Float.intBitsToFloat(s[i + f.position + 1]), z = Float.intBitsToFloat(s[i + f.position + 2]);
            int nn = lit && f.normal >= 0 ? s[i + f.normal] : 0, cc = fixed ? 0 : s[i + f.color];
            if (fresh || nn != normal || cc != rgba) {
                if (lit && f.normal >= 0 && (fresh || nn != normal)) shade(n, rescale, (byte) nn / 127f, (byte) (nn >> 8) / 127f, (byte) (nn >> 16) / 127f);
                if (fixed) color(lit, red, green, blue, alpha);
                else color(lit, (cc & 255) / 255f, (cc >> 8 & 255) / 255f, (cc >> 16 & 255) / 255f, (cc >>> 24) / 255f);
                normal = nn;
                rgba = cc;
                fresh = false;
            }
            v[o] = Float.floatToRawIntBits(m0 * x + m4 * y + m8 * z + m12);
            v[o + 1] = Float.floatToRawIntBits(m1 * x + m5 * y + m9 * z + m13);
            v[o + 2] = Float.floatToRawIntBits(m2 * x + m6 * y + m10 * z + m14);
            v[o + 3] = cr;
            v[o + 4] = cg;
            v[o + 5] = cb;
            v[o + 6] = ca;
            if (f.texture >= 0) {
                if (moved) {
                    float a = Float.intBitsToFloat(s[i + f.texture]), c = Float.intBitsToFloat(s[i + f.texture + 1]);
                    v[o + 7] = Float.floatToRawIntBits(t[q] * a + t[q + 4] * c + t[q + 12]);
                    v[o + 8] = Float.floatToRawIntBits(t[q + 1] * a + t[q + 5] * c + t[q + 13]);
                } else {
                    v[o + 7] = s[i + f.texture];
                    v[o + 8] = s[i + f.texture + 1];
                }
            } else {
                v[o + 7] = Float.floatToRawIntBits(t[q] * u0 + t[q + 4] * v0 + t[q + 12]);
                v[o + 8] = Float.floatToRawIntBits(t[q + 1] * u0 + t[q + 5] * v0 + t[q + 13]);
            }
            v[o + 9] = useLight ? s[i + f.light] : light;
            o += V;
        }
        b.n = o;
        added();
    }

    /** Strips and fans as loose triangles, line strips as loose lines, in the order OpenGL draws them. Returns the new number of vertices. */
    static int loose(int mode, int[] s, int count, int size) {
        int n = count < 3 && mode != 3 ? 0 : mode == 3 ? (count - 1) * 2 : mode == 8 ? (count / 2 - 1) * 4 : (count - 2) * 3;
        if (n <= 0) return 0;
        if (out.length < n * size) out = new int[Math.max(n * size, out.length * 2)];
        int o = 0;
        if (mode == 3) for (int i = 0; i + 1 < count; i++) { o = copy(s, i, size, o); o = copy(s, i + 1, size, o); }
        else if (mode == 8) for (int i = 0; i + 3 < count; i += 2) { o = copy(s, i, size, o); o = copy(s, i + 1, size, o); o = copy(s, i + 3, size, o); o = copy(s, i + 2, size, o); }
        else if (mode == 5) for (int i = 0; i + 2 < count; i++) { int a = i & 1; o = copy(s, i + a, size, o); o = copy(s, i + 1 - a, size, o); o = copy(s, i + 2, size, o); }
        else for (int i = 1; i + 1 < count; i++) { o = copy(s, 0, size, o); o = copy(s, i, size, o); o = copy(s, i + 1, size, o); }
        return n;
    }

    static int[] out = new int[4096];

    private static int copy(int[] s, int v, int size, int o) {
        System.arraycopy(s, v * size, out, o, size);
        return o + size;
    }
}
