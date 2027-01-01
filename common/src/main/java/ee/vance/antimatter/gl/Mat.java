package ee.vance.antimatter.gl;

/** 4x4 matrices the way OpenGL keeps them (column by column) inside larger float arrays, and a stack of them. */
public final class Mat {
    public final float[] m;
    /** Where the current matrix starts in {@link #m}. */
    public int p;
    /** Grows with every change, so others see cheaply that something changed. */
    public int version;

    public Mat(int depth) {
        m = new float[depth * 16];
        identity(m, 0);
    }

    public void push() {
        if (p + 16 == m.length) return; // OpenGL would only note an error
        System.arraycopy(m, p, m, p + 16, 16);
        p += 16;
    }

    public void pop() {
        if (p == 0) return;
        p -= 16;
        version++;
    }

    public void identity() { identity(m, p); version++; }
    public void translate(float x, float y, float z) { translate(m, p, x, y, z); version++; }
    public void scale(float x, float y, float z) { scale(m, p, x, y, z); version++; }
    public void multiply(float[] b, int q) { multiply(m, p, b, q, m, p); version++; }

    /** glRotatef: an angle in degrees around any axis. */
    public void rotate(float angle, float x, float y, float z) { rotate(m, p, angle, x, y, z); version++; }

    public boolean isIdentity() { return isIdentity(m, p); }

    public static void identity(float[] m, int p) {
        for (int i = 0; i < 16; i++) m[p + i] = i % 5 == 0 ? 1 : 0;
    }

    public static boolean isIdentity(float[] m, int p) {
        for (int i = 0; i < 16; i++) if (m[p + i] != (i % 5 == 0 ? 1 : 0)) return false;
        return true;
    }

    public static boolean same(float[] a, int p, float[] b, int q) {
        for (int i = 0; i < 16; i++) if (a[p + i] != b[q + i]) return false;
        return true;
    }

    public static void translate(float[] m, int p, float x, float y, float z) {
        m[p + 12] += m[p] * x + m[p + 4] * y + m[p + 8] * z;
        m[p + 13] += m[p + 1] * x + m[p + 5] * y + m[p + 9] * z;
        m[p + 14] += m[p + 2] * x + m[p + 6] * y + m[p + 10] * z;
        m[p + 15] += m[p + 3] * x + m[p + 7] * y + m[p + 11] * z;
    }

    public static void scale(float[] m, int p, float x, float y, float z) {
        for (int i = 0; i < 4; i++) {
            m[p + i] *= x;
            m[p + 4 + i] *= y;
            m[p + 8 + i] *= z;
        }
    }

    public static void rotate(float[] m, int p, float angle, float x, float y, float z) {
        double a = angle * (Math.PI / 180);
        float s = Trig.sin(a), c = Trig.cos(a);
        if (x == 0 && y == 0) {
            if (z == 0) return;
            rotateZ(m, p, z < 0 ? -s : s, c);
        } else if (x == 0 && z == 0) {
            rotateY(m, p, y < 0 ? -s : s, c);
        } else if (y == 0 && z == 0) {
            rotateX(m, p, x < 0 ? -s : s, c);
        } else {
            float l = 1 / (float) Math.sqrt(x * x + y * y + z * z), t = 1 - c;
            x *= l;
            y *= l;
            z *= l;
            float r00 = x * x * t + c, r10 = y * x * t + z * s, r20 = z * x * t - y * s;
            float r01 = x * y * t - z * s, r11 = y * y * t + c, r21 = z * y * t + x * s;
            float r02 = x * z * t + y * s, r12 = y * z * t - x * s, r22 = z * z * t + c;
            for (int i = p; i < p + 4; i++) {
                float a0 = m[i], a1 = m[i + 4], a2 = m[i + 8];
                m[i] = a0 * r00 + a1 * r10 + a2 * r20;
                m[i + 4] = a0 * r01 + a1 * r11 + a2 * r21;
                m[i + 8] = a0 * r02 + a1 * r12 + a2 * r22;
            }
        }
    }

    /** Turns by an angle whose sine and cosine are known, around one of the three axes. */
    public static void rotateX(float[] m, int p, float s, float c) {
        for (int i = p; i < p + 4; i++) {
            float b = m[i + 4], d = m[i + 8];
            m[i + 4] = b * c + d * s;
            m[i + 8] = d * c - b * s;
        }
    }

    public static void rotateY(float[] m, int p, float s, float c) {
        for (int i = p; i < p + 4; i++) {
            float a = m[i], d = m[i + 8];
            m[i] = a * c - d * s;
            m[i + 8] = a * s + d * c;
        }
    }

    public static void rotateZ(float[] m, int p, float s, float c) {
        for (int i = p; i < p + 4; i++) {
            float a = m[i], b = m[i + 4];
            m[i] = a * c + b * s;
            m[i + 4] = b * c - a * s;
        }
    }

    /** o = a * b; o may be a or b. */
    public static void multiply(float[] a, int p, float[] b, int q, float[] o, int r) {
        float a0 = a[p], a1 = a[p + 1], a2 = a[p + 2], a3 = a[p + 3], a4 = a[p + 4], a5 = a[p + 5], a6 = a[p + 6], a7 = a[p + 7];
        float a8 = a[p + 8], a9 = a[p + 9], a10 = a[p + 10], a11 = a[p + 11], a12 = a[p + 12], a13 = a[p + 13], a14 = a[p + 14], a15 = a[p + 15];
        boolean over = b == o;
        float[] from = b;
        if (over) System.arraycopy(b, q, from = new float[16], 0, 16);
        int f = over ? 0 : q;
        for (int i = 0; i < 4; i++) {
            float x = from[f + i * 4], y = from[f + i * 4 + 1], z = from[f + i * 4 + 2], w = from[f + i * 4 + 3];
            o[r + i * 4] = a0 * x + a4 * y + a8 * z + a12 * w;
            o[r + i * 4 + 1] = a1 * x + a5 * y + a9 * z + a13 * w;
            o[r + i * 4 + 2] = a2 * x + a6 * y + a10 * z + a14 * w;
            o[r + i * 4 + 3] = a3 * x + a7 * y + a11 * z + a15 * w;
        }
    }

    /** glOrtho as a matrix of its own. */
    public static void ortho(float[] o, double left, double right, double bottom, double top, double near, double far) {
        java.util.Arrays.fill(o, 0, 16, 0);
        o[0] = (float) (2 / (right - left));
        o[5] = (float) (2 / (top - bottom));
        o[10] = (float) (-2 / (far - near));
        o[12] = (float) (-(right + left) / (right - left));
        o[13] = (float) (-(top + bottom) / (top - bottom));
        o[14] = (float) (-(far + near) / (far - near));
        o[15] = 1;
    }

    /** gluPerspective as LWJGL works it out, step by step in the same precision. False when it does nothing. */
    public static boolean perspective(float[] o, float fovy, float aspect, float near, float far) {
        float rad = fovy / 2 * (float) Math.PI / 180, depth = far - near, sine = (float) Math.sin(rad);
        if (depth == 0 || sine == 0 || aspect == 0) return false;
        float cot = (float) Math.cos(rad) / sine;
        java.util.Arrays.fill(o, 0, 16, 0);
        o[0] = cot / aspect;
        o[5] = cot;
        o[10] = -(far + near) / depth;
        o[11] = -1;
        o[14] = -2 * near * far / depth;
        return true;
    }

    /**
     * How normals turn into the space of the eye: the inverse of the upper left 3x3, transposed. n[0..2] is what x adds, n[3..5] y, n[6..8] z.
     * Returns the factor of GL_RESCALE_NORMAL, 0 when the matrix cannot be inverted.
     */
    public static float normals(float[] m, int p, float[] n) {
        float a = m[p], b = m[p + 4], c = m[p + 8], d = m[p + 1], e = m[p + 5], f = m[p + 9], g = m[p + 2], h = m[p + 6], i = m[p + 10];
        float c0 = e * i - f * h, c1 = f * g - d * i, c2 = d * h - e * g, det = a * c0 + b * c1 + c * c2;
        if (det == 0) {
            java.util.Arrays.fill(n, 0, 9, 0);
            return 0;
        }
        float r = 1 / det;
        n[0] = c0 * r;                  // column of x: first row of the inverse
        n[1] = (c * h - b * i) * r;
        n[2] = (b * f - c * e) * r;
        n[3] = c1 * r;
        n[4] = (a * i - c * g) * r;
        n[5] = (c * d - a * f) * r;
        n[6] = c2 * r;                  // third row of the inverse: what the factor is made of
        n[7] = (b * g - a * h) * r;
        n[8] = (a * e - b * d) * r;
        return 1 / (float) Math.sqrt(n[6] * n[6] + n[7] * n[7] + n[8] * n[8]);
    }
}
