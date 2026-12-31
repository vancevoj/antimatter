package ee.vance.antimatter.capes;

import java.util.Random;

/**
 * A player for the tests of the cape: moves by the game's rules, poses the limbs with the game's formulas (HumanoidModel),
 * and knows every part as a solid box with the outer layer of the skin or with armour on. Says how deep the cloth is in it.
 */
final class CapeAnatomy {
    double vx, vy, vz, y;
    float yaw, yawFrom, stride, pace, paceFrom, swim, attack, attackFrom, headPitch, headYaw, age;
    int wears;
    boolean sneaks, sits, water, holds, jumps, ground = true;
    /** What the player does: forwards, to the left, sprints; strikes again and again. */
    float fore, left;
    boolean sprints, strikes;
    private int swing = -1;

    void tick() {
        age++;
        double a = Math.toRadians(yaw);
        yawFrom = yaw;
        yaw += turnBy;
        double push = sits ? 0 : (sneaks ? 0.03 : sprints ? 0.127 : 0.098);
        vx = vx * (ground ? 0.546 : 0.91) + (left * Math.cos(a) - fore * Math.sin(a)) * push * (ground ? 1 : 0.2);
        vz = vz * (ground ? 0.546 : 0.91) + (fore * Math.cos(a) + left * Math.sin(a)) * push * (ground ? 1 : 0.2);
        if (ground && jumps) vy = 0.42;
        else vy = y > 0 || vy > 0 ? (vy - 0.08) * 0.98 : 0;
        y = Math.max(y + vy, 0);
        ground = y == 0;
        if (ground && vy < 0) vy = 0;
        paceFrom = pace;
        pace += (Math.min(sits ? 0 : (float) Math.hypot(vx, vz) * 4, 1) - pace) * 0.4F;
        stride += pace;
        swim = Math.clamp(swim + (water ? 0.09F : -0.09F), 0, 1);
        attackFrom = attack;
        if (strikes && swing < 0) swing = 0;
        if (swing >= 0 && ++swing > 6) swing = strikes ? 1 : -1;
        attack = swing < 0 ? 0 : swing / 6F;
        if (attack < attackFrom) attackFrom = attack == 0 ? 1 : 0;
    }

    float turnBy;

    void feed(CapeMotion cape, long t, float partial) {
        float tilt = swim > 0 ? swim * -1.5707964F : 0;
        cape.tick(t, (float) vx, (float) vy, (float) vz, yawFrom, yaw, sneaks ? 0.5F : 0, tilt, wears, paceFrom, pace, swim, water, sits, swing >= 0);
        cape.sample(partial);
    }

    /** x, y, z of the pivot, the three turns, then the box: from and to. */
    final float[][] parts = new float[6][];
    private float bodyYaw;

    /** Poses everything for this part of the tick and tells the cape's body about it as the game's hooks do. */
    void pose(CapeBody body, CapeMotion cape, float partial) {
        float headPitch = this.headPitch;
        float at = stride - pace * (1 - partial), speed = Math.min(paceFrom + (pace - paceFrom) * partial, 1), f = attackFrom + (attack - attackFrom) * partial, ticks = age + partial;
        float right = cos(at * 0.6662F + PI) * speed, left = cos(at * 0.6662F) * speed, legR = cos(at * 0.6662F) * 1.4F * speed, legL = cos(at * 0.6662F + PI) * 1.4F * speed, legYaw = 0.005F, legRoll = 0.005F;
        if (sits) {
            right -= PI / 5;
            left -= PI / 5;
            legR = legL = -1.4137167F;
            legYaw = PI / 10;
            legRoll = 0.07853982F;
        }
        if (holds) right = right * 0.5F - PI / 10;
        bodyYaw = 0;
        float rightYaw = 0, leftYaw = 0, rightRoll = 0;
        if (f > 0) {
            bodyYaw = (float) Math.sin(Math.sqrt(f) * Math.PI * 2) * 0.2F;
            rightYaw = leftYaw = bodyYaw;
            left += bodyYaw;
            float g = 1 - f;
            g = 1 - g * g * g * g;
            right -= (float) Math.sin(g * Math.PI) * 1.2F + (float) Math.sin(f * Math.PI) * -(headPitch - 0.7F) * 0.75F;
            rightYaw += bodyYaw * 2;
            rightRoll = (float) Math.sin(f * Math.PI) * -0.4F;
        }
        float down = sneaks ? 3.2F : 0;
        if (sneaks) {
            right += 0.4F;
            left += 0.4F;
        }
        float bob = cos(ticks * 0.09F) * 0.05F + 0.05F, nod = (float) Math.sin(ticks * 0.067F) * 0.05F;
        rightRoll += bob;
        float leftRoll = -bob;
        right += nod;
        left -= nod;
        if (swim > 0) {
            legR += (0.3F * cos(at / 3) - legR) * swim;
            legL += (0.3F * cos(at / 3 + PI) - legL) * swim;
            // the strokes, as HumanoidModel has them
            float beat = at % 26, up = 0, roll = PI;
            if (beat < 14) roll = PI + 1.8707964F * (beat * beat - 65 * beat) / (14 * 14 - 65 * 14);
            else if (beat < 22) {
                up = PI / 2 * (beat - 14) / 8;
                roll = 5.012389F - 1.8707964F * (beat - 14) / 8;
            } else up = PI / 2 * (1 - (beat - 22) / 4);
            float a = f > 0 ? 0 : swim;
            left += turn(up - left) * swim;
            leftYaw += turn(PI - leftYaw) * swim;
            leftRoll += turn(roll - leftRoll) * swim;
            right += (up - right) * a;
            rightYaw += (PI - rightYaw) * a;
            rightRoll += (2 * PI - roll - rightRoll) * a;
            headPitch += (-PI / 4 - headPitch) * swim;
        }
        float sin = (float) Math.sin(bodyYaw) * 5, cos = (float) Math.cos(bodyYaw) * 5, legY = sneaks ? 12.2F : 12, legZ = sneaks ? 4 : 0, neck = sneaks ? 4.2F : 0;
        boolean chest = (wears & 1) != 0, legs = (wears & 2) != 0, feet = (wears & 4) != 0;
        float a = chest ? 1 : 0.25F, b = chest ? 1 : 0.25F, l = legs ? 0.5F : 0.25F, h = (wears & 8) != 0 ? 1 : 0.5F;
        parts[0] = new float[]{0, down, 0, sneaks ? 0.5F : 0, bodyYaw, 0, -4 - b, -b, -2 - b, 4 + b, 12 + b, 2 + b};
        parts[1] = new float[]{-cos, 2 + down, sin, right, rightYaw, rightRoll, -3 - a, -2 - a, -2 - a, 1 + a, 10 + a, 2 + a};
        parts[2] = new float[]{cos, 2 + down, -sin, left, leftYaw, leftRoll, -1 - a, -2 - a, -2 - a, 3 + a, 10 + a, 2 + a};
        parts[3] = new float[]{-1.9F, legY, legZ, legR, legYaw, legRoll, -2 - l, -l, -2 - l, 2 + l, 12 + l, 2 + l};
        parts[4] = new float[]{1.9F, legY, legZ, legL, -legYaw, -legRoll, -2 - l, -l, -2 - l, 2 + l, 12 + l, 2 + l};
        parts[5] = new float[]{0, neck, 0, headPitch, headYaw, 0, -4 - h, -8 - h, -4 - h, 4 + h, h, 4 + h};
        body.body(parts[0][1], parts[0][3], bodyYaw, wears, sits, cape.pushed);
        for (int i = 1; i < 3; i++) body.arm(parts[i][1], parts[i][3], parts[i][4], parts[i][5]);
        for (int i = 3; i < 5; i++) body.leg(parts[i][1], parts[i][2], parts[i][3], parts[i][4], parts[i][5]);
        body.head(neck, headPitch, headYaw);
        this.feet = feet;
        this.legs = legs && !chest;
    }

    private static float turn(float x) {
        float f = x % (2 * PI);
        return f < -PI ? f + 2 * PI : f >= PI ? f - 2 * PI : f;
    }

    private boolean feet, legs;
    private static final float PI = (float) Math.PI;

    private static float cos(float x) {
        return (float) Math.cos(x);
    }

    /** What {@link #check} found worst: how deep, in which part, at which row. */
    double deepest;
    /** How deep the edge of the hat lies in the cloth, at most half of its thickness. */
    double rim;
    String where;
    private final double[] point = new double[3];

    /** The mesh as the game draws it (in the frame of the turned body) against all parts, both ways: points all over the cloth in the boxes, and points all over the boxes in the cloth. */
    void check(CapeMesh mesh, String when) {
        check(mesh, when, 0.02);
    }

    void check(CapeMesh mesh, String when, double grain) {
        int rows = mesh.rows;
        float lean = parts[0][3];
        edge(mesh, when);
        boolean[] under = new boolean[9];
        java.util.Arrays.fill(under, true);
        for (int j = 0; j <= rows; j++) for (int half = 0; half < (j < rows ? 2 : 1); half++) for (int across = 0; across <= 8; across++) for (int face = 1, out = 0; face >= 0; face--) {
            for (int c = 0; c < 3; c++) {
                double here = mix(mesh, j, across / 8.0, face, c);
                point[c] = half == 0 ? here : (here + mix(mesh, j + 1, across / 8.0, face, c)) / 2;
            }
            double px = point[0], py = point[1] * Math.cos(lean) - point[2] * Math.sin(lean) + parts[0][1], pz = point[1] * Math.sin(lean) + point[2] * Math.cos(lean);
            double x = px * Math.cos(bodyYaw) + pz * Math.sin(bodyYaw), z = -px * Math.sin(bodyYaw) + pz * Math.cos(bodyYaw), s = (j + half * 0.5) * 16 / rows;
            for (int i = 0; i < 6; i++) {
                double d = inside(i, x, py, z);
                if (i == 5 && under[across]) { // the shoulders are under the head, there it begins; once out it stays out
                    if (d == 0) out++;
                    if (out == 2 && s > COLLAR) under[across] = false;
                    continue;
                }
                if (d > deepest) note(d, i, s, across, when);
                if (legs && i == 0) { // leggings show from the waist down
                    d = inside(parts[0], -4.5, 7, -2.5, 4.5, 12.5, 2.5, x, py, z);
                    if (d > deepest) note(d, i, s, across, when);
                }
                if (feet && (i == 3 || i == 4)) {
                    d = boot(i, x, py, z);
                    if (d > deepest) note(d, i, s, across, when);
                }
            }
        }
        // edges and backs of the boxes in the cloth
        for (int i = 0; i < 5; i++) {
            float[] p = parts[i];
            for (int u = 0; u <= 12; u++) for (int v = 0; v <= 24; v++) {
                double bx = p[6] + (p[9] - p[6]) * u / 12, by = p[7] + (p[10] - p[7]) * v / 24;
                toCape(p, bx, by, p[11]);
                double d = inCloth(mesh, point[0], point[1], point[2]);
                if (d > deepest) note(d, i, -by, u, when + " (corner)");
            }
        }
    }

    /** From a part into the frame the cape is drawn in. */
    private void toCape(float[] p, double x, double y, double z) {
        world(p, x, y, z);
        float lean = parts[0][3];
        double cx = point[0] * Math.cos(bodyYaw) - point[2] * Math.sin(bodyYaw), cz = point[0] * Math.sin(bodyYaw) + point[2] * Math.cos(bodyYaw), cy = point[1] - parts[0][1];
        point[0] = cx;
        point[1] = cy * Math.cos(lean) + cz * Math.sin(lean);
        point[2] = cz * Math.cos(lean) - cy * Math.sin(lean);
    }

    /**
     * The shoulders are under the head, so the cape begins there. Further down than the hat or the helmet reaches on its own
     * ({@link #COLLAR}) the point of its lower edge that is furthest back may not lie in the cloth: the cape comes out below it.
     */
    private void edge(CapeMesh m, String when) {
        float[] p = parts[5];
        double most = -9, at = 0;
        int which = 0;
        for (int e = 0; e < 3; e++) for (int u = 0; u <= 12; u++) {
            double f = u / 12.0;
            toCape(p, e == 0 ? p[6] + (p[9] - p[6]) * f : e == 1 ? p[6] : p[9], p[10], e == 0 ? p[11] : p[11] - (p[11] - p[8]) * f);
            for (int j = 0; j < m.rows; j++) {
                double d = 0, l = 0, side = 0, out = 0;
                for (int c = 0; c < 3; c++) {
                    double a = (mix(m, j, 0.5, 0, c) + mix(m, j, 0.5, 1, c)) / 2, b = (mix(m, j + 1, 0.5, 0, c) + mix(m, j + 1, 0.5, 1, c)) / 2, q = point[c] - a;
                    d += q * (b - a);
                    l += (b - a) * (b - a);
                    side += q * m.facing[j * 6 + 3 + c];
                    out += q * m.facing[j * 6 + c];
                }
                if (d < 0) break;
                if (d > l) continue;
                if (Math.abs(side) < 5 && out > most) {
                    most = out;
                    at = (j + d / l) * 16 / m.rows;
                    which = u + e * 100;
                }
                break;
            }
        }
        rim = at > COLLAR ? Math.max(0.5 - Math.abs(most), 0) : 0;
    }

    private static final double COLLAR = 2;

    private void note(double d, int part, double row, int across, String when) {
        deepest = d;
        where = String.format(java.util.Locale.ROOT, "%.3f in the %s at %.1f down, %d across, %s", d, new String[]{"back", "right arm", "left arm", "right leg", "left leg", "head"}[part], row, across, when);
    }

    static double mix(CapeMesh m, int row, double across, int face, int c) {
        int k = row * 12 + face * 6 + c;
        return m.corner[k] + (m.corner[k + 3] - m.corner[k]) * across;
    }

    /** From a part into the player's model. */
    private void world(float[] p, double x, double y, double z) {
        double sx = Math.sin(p[3]), cx = Math.cos(p[3]), sy = Math.sin(p[4]), cy = Math.cos(p[4]), sz = Math.sin(p[5]), cz = Math.cos(p[5]);
        double y1 = y * cx - z * sx, z1 = y * sx + z * cx, x2 = x * cy + z1 * sy, z2 = -x * sy + z1 * cy;
        point[0] = x2 * cz - y1 * sz + p[0];
        point[1] = x2 * sz + y1 * cz + p[1];
        point[2] = z2 + p[2];
    }

    /** How deep a point of the model is in a part: to its nearest side, 0 outside. */
    private double inside(int i, double x, double y, double z) {
        return inside(parts[i], parts[i][6], parts[i][7], parts[i][8], parts[i][9], parts[i][10], parts[i][11], x, y, z);
    }

    /** The boot is wider, only the lower half of it is seen. */
    private double boot(int i, double x, double y, double z) {
        return inside(parts[i], -3, 6, -3, 3, 13, 3, x, y, z);
    }

    private static double inside(float[] p, double x0, double y0, double z0, double x1, double y1, double z1, double x, double y, double z) {
        x -= p[0];
        y -= p[1];
        z -= p[2];
        double sx = Math.sin(p[3]), cx = Math.cos(p[3]), sy = Math.sin(p[4]), cy = Math.cos(p[4]), sz = Math.sin(p[5]), cz = Math.cos(p[5]);
        double a = x * cz + y * sz, b = -x * sz + y * cz, c = a * sy + z * cy, u = a * cy - z * sy, v = b * cx + c * sx, w = -b * sx + c * cx;
        return Math.max(0, Math.min(Math.min(Math.min(u - x0, x1 - u), Math.min(v - y0, y1 - v)), Math.min(w - z0, z1 - w)));
    }

    /** How deep a point is in the cloth, from its nearest side. */
    private static double inCloth(CapeMesh m, double x, double y, double z) {
        double worst = 0;
        for (int j = 0; j < m.rows; j++) {
            int f = j * 6;
            double[] a = new double[3], b = new double[3];
            for (int c = 0; c < 3; c++) {
                a[c] = (mix(m, j, 0.5, 0, c) + mix(m, j, 0.5, 1, c)) / 2;
                b[c] = (mix(m, j + 1, 0.5, 0, c) + mix(m, j + 1, 0.5, 1, c)) / 2;
            }
            double dx = b[0] - a[0], dy = b[1] - a[1], dz = b[2] - a[2], l = dx * dx + dy * dy + dz * dz, t = ((x - a[0]) * dx + (y - a[1]) * dy + (z - a[2]) * dz) / l;
            if (t < 0 || t > 1) continue;
            double[] n = new double[3], w = new double[3];
            for (int c = 0; c < 3; c++) {
                n[c] = m.facing[f + c] + (m.facing[f + 6 + c] - m.facing[f + c]) * t;
                w[c] = m.facing[f + 3 + c] + (m.facing[f + 9 + c] - m.facing[f + 3 + c]) * t;
            }
            double qx = x - a[0] - dx * t, qy = y - a[1] - dy * t, qz = z - a[2] - dz * t, u = qx * w[0] + qy * w[1] + qz * w[2], v = qx * n[0] + qy * n[1] + qz * n[2];
            worst = Math.max(worst, Math.min(Math.min(5 - Math.abs(u), 0.5 - Math.abs(v)), Math.min(t, 1 - t) * Math.sqrt(l) + (j > 0 && j < m.rows - 1 ? 9 : 0)));
        }
        return worst;
    }

    /** What the player does next, anything at all. */
    void wild(Random r) {
        if (r.nextInt(14) == 0) {
            fore = r.nextInt(4) == 0 ? -1 : r.nextInt(3) == 0 ? 0 : 1;
            left = r.nextInt(3) == 0 ? r.nextInt(3) - 1 : 0;
            sprints = fore > 0 && r.nextBoolean();
        }
        if (r.nextInt(9) == 0) turnBy = r.nextInt(3) == 0 ? (r.nextFloat() - 0.5F) * 100 : r.nextInt(2) == 0 ? (r.nextFloat() - 0.5F) * 24 : 0;
        if (r.nextInt(25) == 0) sneaks = r.nextInt(3) == 0 && !sits;
        if (r.nextInt(120) == 0) sits = r.nextInt(5) == 0;
        if (sits) sneaks = false;
        if (r.nextInt(60) == 0) water = r.nextInt(5) == 0 && !sits;
        if (water || swim > 0.5F) { // one swims forwards only, and does not duck
            sneaks = false;
            fore = 1;
            left = 0;
        }
        if (r.nextInt(40) == 0) strikes = r.nextInt(3) == 0;
        if (r.nextInt(40) == 0) holds = r.nextBoolean();
        if (r.nextInt(150) == 0) wears = r.nextInt(16);
        jumps = r.nextInt(12) == 0 && !sits;
        headYaw = Math.clamp(headYaw + (r.nextFloat() - 0.5F) * 0.5F, -0.87F, 0.87F);
        headPitch = Math.clamp(headPitch + (r.nextFloat() - 0.5F) * 0.4F, looksUp, 1.4F);
    }

    /** How far up the player looks at most (radians, up is less). */
    float looksUp = -0.5F;
}
