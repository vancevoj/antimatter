package ee.vance.antimatter.capes;

import java.util.Arrays;

/**
 * The cape as a piece of cloth that neither stretches nor slides in its threads: eight links of two pixels from the
 * shoulders down, ten wide. Its shape is said by three things only: how far every link is lifted, how far the cloth is
 * turned about its own length there, and how far the whole hangs to the side. {@link #hold} keeps it out of the player:
 * where something is in the way it is lifted a little, spread over the links above, so that it lies on it without a fold.
 * As every link goes down or out and none folds back, the cloth can never meet itself. Knows nothing of the game.
 */
final class CapeCloth {
    static final int LINKS = 8;
    static final float LINK = 16F / LINKS, HALF = 0.5F, WIDE = 5;
    /** Between the cloth and what it lies on, more where it is drawn with fewer rows. */
    static final float GAP = 0.18F;
    /** The most one link is bent against the next, lifted at most, and how softly a limb ends. */
    private static final float FOLD = 0.35F, HIGHEST = 1.45F, EDGE = 1.5F;
    private static final int TRIES = 6;

    final float[] lift = new float[LINKS], turn = new float[LINKS];
    float side;
    /** The middle of the lower end of every link, the way it goes, the way it faces, and along its width. */
    final float[] x = new float[LINKS], y = new float[LINKS], z = new float[LINKS], wayX = new float[LINKS], wayY = new float[LINKS], wayZ = new float[LINKS],
            faceX = new float[LINKS], faceY = new float[LINKS], faceZ = new float[LINKS], alongX = new float[LINKS], alongY = new float[LINKS], alongZ = new float[LINKS];
    private float startY, startZ;
    /** How much further out it is fixed, so that no corner of its upper edge dips into the shoulders as the whole hangs to the side. */
    float spare;
    private float spareY, spareZ;
    /** How much every link must be lifted, and the most the head leaves room for. */
    private final float[] need = new float[LINKS], under = new float[LINKS];
    private boolean needs;
    private float fold = FOLD;

    /** Lays the links one after the other from the shoulders down, each bent and turned against the one above. */
    void lay() {
        float a = lift[0] = ee.vance.antimatter.plain.Old.clamp(lift[0], 0, Math.min(HIGHEST, under[0])), sa = CapeMotion.sin(a), ca = CapeMotion.cos(a), ss = CapeMotion.sin(side), cs = CapeMotion.cos(side);
        float nx = 0, ny = -sa, nz = ca, dx = -ss, dy = cs * ca, dz = cs * sa, wx = cs, wy = ss * ca, wz = ss * sa, px = 0, py = startY = HALF * ny + spareY, pz = startZ = HALF * nz + spareZ, turned = 0;
        for (int i = 0; i < LINKS; i++) {
            if (i > 0) {
                float b = ee.vance.antimatter.plain.Old.clamp(ee.vance.antimatter.plain.Old.clamp(lift[i], a - fold, Math.min(a + fold, HIGHEST)), -0.1F, Math.max(under[i], a - fold));
                sa = CapeMotion.sin(b - a);
                ca = (float) Math.sqrt(1 - sa * sa);
                lift[i] = a = b;
                float ox = dx, oy = dy, oz = dz;
                dx = ca * ox + sa * nx;
                dy = ca * oy + sa * ny;
                dz = ca * oz + sa * nz;
                nx = ca * nx - sa * ox;
                ny = ca * ny - sa * oy;
                nz = ca * nz - sa * oz;
            }
            // turned: the edges keep their length, so the middle comes up a little
            float bit = turn[i] - turned, st = CapeMotion.sin(bit), ct = (float) Math.sqrt(1 - st * st), down = LINK * (1 - 3.125F * bit * bit), ox = wx, oy = wy, oz = wz;
            turned = turn[i];
            wx = ct * ox - st * nx;
            wy = ct * oy - st * ny;
            wz = ct * oz - st * nz;
            nx = ct * nx + st * ox;
            ny = ct * ny + st * oy;
            nz = ct * nz + st * oz;
            x[i] = px += down * dx;
            y[i] = py += down * dy;
            z[i] = pz += down * dz;
            wayX[i] = dx;
            wayY[i] = dy;
            wayZ[i] = dz;
            faceX[i] = nx;
            faceY[i] = ny;
            faceZ[i] = nz;
            alongX[i] = wx;
            alongY[i] = wy;
            alongZ[i] = wz;
        }
    }

    /** Lays it out clear of the player, by {@code gap}. {@code go}: how fast the links are lifted, where they are on their own; what lies on something does not sink on. */
    void hold(CapeBody body, float[] go, float gap) {
        room(body);
        float leaning = body.lean;
        for (int again = 0; again < TRIES; again++) {
            spare = Math.max(WIDE * Math.abs(CapeMotion.sin(side)) * CapeMotion.sin(lift[0] - leaning) - body.top, 0);
            spareY = -spare * body.wayZ[CapeBody.BACK];
            spareZ = spare * body.wayY[CapeBody.BACK];
            lay();
            Arrays.fill(need, 0);
            needs = false;
            for (int i = 0; i < LINKS; i++) for (int limb = 0; limb < 3; limb++) if (!body.seat || limb == CapeBody.BACK) end(body, i, limb, gap);
            if (body.seat) for (int i = LINKS / 2; i < LINKS; i++) sit(body, i);
            else {
                corner(body, CapeBody.ARM, body.far[CapeBody.ARM], body.thick[CapeBody.ARM], gap);
                corner(body, CapeBody.LEG, body.far[CapeBody.LEG], body.boots, gap);
            }
            corner(body, CapeBody.BACK, body.far[CapeBody.BACK], body.waist, gap);
            if (body.shoulderZ > -1) edge(body.shoulderY, body.shoulderZ, body.from[CapeBody.ARM], body.to[CapeBody.ARM], 0.04F);
            if (!needs) return;
            float most = 0;
            // the limbs come before the head
            if (again > 1) for (int i = 0; i < LINKS; i++) under[i] += 0.3F;
            for (int i = 0; i < LINKS; i++) {
                if (need[i] <= 0) continue;
                most = Math.max(most, need[i]);
                lift[i] += need[i];
                if (go != null && go[i] < 0) go[i] = 0;
            }
            if (most < 0.008F) break; // so little that nothing else can be in the way afterwards
        }
        lay();
    }

    /** Something is so deep in the cloth, so many links down: all of it down to there is lifted a little, what hangs below only goes along. */
    private void press(float deep, float links, float grip) {
        if (deep < 0.012F) return;
        needs = true;
        float each = Math.min(deep * 1.02F / (LINK * Math.max(links, 0.4F) * Math.max(grip, 0.3F)), 0.3F);
        for (int i = 0; i < links; i++) need[i] = Math.max(need[i], each * Math.min(links - i, 1));
    }

    /** The lower end of a link against the back of a limb: which part of its width lies behind the limb, and how deep the deeper end of that is in it. */
    private void end(CapeBody b, int i, int limb, float gap) {
        float ny = -b.wayZ[limb], nz = b.wayY[limb], py = y[i] - b.y[limb], pz = z[i] - b.z[limb], along = py * b.wayY[limb] + pz * b.wayZ[limb];
        float out = py * ny + pz * nz, deepest = limb == CapeBody.BACK ? i > 2 ? b.waist : b.thick[limb] : limb == CapeBody.LEG ? b.thick[limb] + (b.boots - b.thick[limb]) * ee.vance.antimatter.plain.Old.clamp(along - 4.5F, 0, 1) : b.thick[limb];
        float room = deepest + Math.min(gap, b.top + 0.06F * (i + 1)), wx = Math.max(alongX[i], 0.3F), rise = alongY[i] * ny + alongZ[i] * nz, grip = faceY[i] * ny + faceZ[i] * nz;
        if (out - WIDE * Math.abs(rise) - HALF * Math.abs(grip) >= room || along < b.near[limb] - EDGE || along > b.far[limb] + EDGE) return;
        float low = 99, right = Math.min((b.to[limb] - x[i]) / wx, WIDE), left = Math.max((-b.to[limb] - x[i]) / wx, -WIDE), inner = Math.max((b.from[limb] - x[i]) / wx, -WIDE), on = Math.min((-b.from[limb] - x[i]) / wx, WIDE);
        if (inner < right) low = Math.min(inner * rise, right * rise);
        if (left < on) low = Math.min(low, Math.min(left * rise, on * rise));
        float soft = Math.min(Math.min(1 + (along - b.near[limb]) / EDGE, 1), 1 + (b.far[limb] - along) / EDGE);
        press((room + HALF * grip - out - low) * soft, i + 1, grip);
    }

    /** The lower edge at the back of a limb against the cloth between two ends. */
    private void corner(CapeBody b, int limb, float down, float thick, float gap) {
        edge(b.y[limb] + down * b.wayY[limb] - thick * b.wayZ[limb], b.z[limb] + down * b.wayZ[limb] + thick * b.wayY[limb], b.from[limb], b.to[limb], gap);
    }

    /** An edge across the player's back, from so far to so far from the middle on both sides. */
    private void edge(float cy, float cz, float from, float to, float gap) {
        float px = 0, py = startY, pz = startZ, ox = 1, oy = 0, oz = 0;
        for (int i = 0; i < LINKS; i++) {
            float t = (cy - py) * wayY[i] + (cz - pz) * wayZ[i], long_ = (x[i] - px) * wayX[i] + (y[i] - py) * wayY[i] + (z[i] - pz) * wayZ[i];
            if (t <= long_ || i == LINKS - 1) {
                if (t > long_ + EDGE) return;
                float f = ee.vance.antimatter.plain.Old.clamp(t / long_, 0, 1), mx = px + (x[i] - px) * f, wx = ox + (alongX[i] - ox) * f, wy = oy + (alongY[i] - oy) * f, wz = oz + (alongZ[i] - oz) * f;
                float nx = wy * wayZ[i] - wz * wayY[i], ny = wz * wayX[i] - wx * wayZ[i], nz = wx * wayY[i] - wy * wayX[i];
                float across = (cy - py - (y[i] - py) * f) * ny + (cz - pz - (z[i] - pz) * f) * nz, reach = WIDE * Math.abs(wx), most = -99;
                // the part of the edge that the cloth covers, on both sides
                float right = Math.min(to, mx + reach), left = Math.max(-to, mx - reach), inner = Math.max(from, mx - reach), on = Math.min(-from, mx + reach);
                if (inner < right) most = Math.max((inner - mx) * nx, (right - mx) * nx);
                if (left < on) most = Math.max(most, Math.max((left - mx) * nx, (on - mx) * nx));
                if (most > -99) press((across + most + HALF + gap) * Math.min(1 + (long_ - t) / EDGE, 1), i + f, 1);
                return;
            }
            px = x[i];
            py = y[i];
            pz = z[i];
            ox = alongX[i];
            oy = alongY[i];
            oz = alongZ[i];
        }
    }

    /** The end lies down on a seat instead of going through it. */
    private void sit(CapeBody b, int i) {
        float deep = y[i] + WIDE * Math.abs(alongY[i]) + HALF * Math.abs(faceY[i]) + 0.05F - b.floor;
        if (deep < 0.012F) return;
        needs = true;
        // all of it down to there is lifted by one angle, so much that the end comes up by as much as it is too deep
        float outward = Math.max(z[i], 0), each = Math.min(((float) Math.sqrt(outward * outward + 2 * y[i] * deep) - outward) / y[i] * 1.03F, 0.5F);
        for (int j = 0; j <= i; j++) need[j] = Math.max(need[j], each);
    }

    /**
     * How far the head leaves the upper links free: they come out below the edge of the hat when the player looks up. Where
     * there is no room for the cloth between that edge and the shoulders, it lies over the edge instead.
     */
    private void room(CapeBody b) {
        Arrays.fill(under, 9);
        fold = FOLD;
        if (!b.crown || b.headZ <= 0.5F || b.headY < 1.8F) return;
        float far = (float) Math.sqrt(b.headY * b.headY + b.headZ * b.headZ), thick = 2 * HALF + 0.12F;
        float most = (float) (Math.atan2(b.headZ, b.headY) - Math.asin(Math.min(thick / far, 1))), free = Math.max(Math.max(1.3F - b.headZ, 0) * 1.3F, Math.max(3 - b.headY, 0) * 0.9F);
        most = Math.max(most, 0.09F) + free * free * 2;
        if (most > HIGHEST) return;
        fold = FOLD + 0.2F * ee.vance.antimatter.plain.Old.clamp(1 - most, 0, 1); // the cloth has to come out from under the head
        float links = (float) Math.sqrt(Math.max(far * far - thick * thick, 0)) / LINK;
        for (int i = 0; i < LINKS; i++) under[i] = most + Math.max(i - links, 0) * fold;
    }
}
