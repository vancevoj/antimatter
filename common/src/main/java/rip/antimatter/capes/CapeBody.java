package rip.antimatter.capes;

import rip.antimatter.early.Old;

/**
 * What a cape has to stay out of, as the player stands right now: the back, the legs, the arms and the head, each with
 * the outer layer of the skin or with the armour on it, and the seat. Pixels of the player's model, y down and z out of
 * the back, seen from where the cape is fixed. Knows nothing of the game.
 */
public final class CapeBody {
    public static final int CHEST = 1, LEGS = 2, FEET = 4, HEAD = 8;
    static final int BACK = 0, LEG = 1, ARM = 2;
    private static final float LAYER = 0.25F;

    /** Per limb where it is held, the way down along it, how thick it is from there to its back, how far it goes up and down from there, and from where to where on both sides of the middle. */
    final float[] y = new float[3], z = new float[3], wayY = new float[3], wayZ = new float[3], thick = new float[3], near = new float[3], far = new float[3], from = new float[3], to = new float[3];
    /** The lower edge of the head behind the neck; how far the cape is fixed out of the back; the height of a seat. */
    float headY, headZ, top, floor, waist, extra, shoulderY, shoulderZ, boots, lean;
    boolean crown, seat;

    /** How much further out the shoulders push the cape when an arm swings forwards up to this angle, or strikes: the upper edge at the back of the arm. */
    static float shoulder(float fore, boolean strikes, int wears) {
        float wide = (wears & CHEST) != 0 ? 3 : 2 + LAYER, up = strikes ? 0.7853982F : Old.clamp(fore, 0, 0.7853982F);
        return wide * (CapeMotion.sin(up) + CapeMotion.cos(up) - 1) + (strikes ? (wide - 1) * 0.43F : 0);
    }

    private void limb(int i, float py, float pz, float back, float deep, float up, float down, float inner, float outer) {
        y[i] = py;
        z[i] = pz;
        wayY[i] = CapeMotion.cos(back);
        wayZ[i] = CapeMotion.sin(back);
        thick[i] = deep;
        near[i] = -up;
        far[i] = down;
        from[i] = inner;
        to[i] = outer;
    }

    /**
     * Everything in the player's model as the game poses it: heights and angles (radians) of the body, of the arm and the
     * leg that is further back, how far the hips are turned against the shoulders, and the head up or down and to the
     * side. {@code pushed}: how far the shoulders push the cape out.
     */
    private void pose(float bodyY, float lean, float armY, float armBack, float armSide, float topY, float topZ, float pushed, float legY, float legZ, float legBack, float legSide,
                      float neckY, float pitch, float yaw, int wears, boolean seat) {
        boolean chest = (wears & CHEST) != 0, legs = (wears & LEGS) != 0, feet = (wears & FEET) != 0;
        float sin = CapeMotion.sin(lean), cos = CapeMotion.cos(lean), up = chest ? -0.85F : 0, base = chest ? 3.15F : 2.4F, fixed = base + pushed;
        // the corner of a lifted shoulder, seen along the back, which leans when the player sneaks
        if (topZ > 0) fixed = Math.max(fixed, (armY - topY - bodyY) * -sin + topZ * cos + 0.1F);
        // the lower edge of the hat, or of a helmet
        float hat = (wears & HEAD) != 0 ? 1 : 0.5F, ps = CapeMotion.sin(pitch), pc = CapeMotion.cos(pitch), deep = hat * ps + (4 + hat) * pc; // turned to the side it only reaches further back
        float atY = bodyY + up * cos - fixed * sin, atZ = up * sin + fixed * cos, body = chest ? 1 : LAYER, arm = chest ? 1 : LAYER, leg = legs ? 0.5F : LAYER;
        top = fixed - 2 - body;
        extra = fixed - (chest ? 3.1F : 2); // the game fixes it on the skin
        waist = 2 + (legs ? Math.max(body, 0.5F) : body);
        limb(BACK, bodyY - atY, -atZ, lean, 2 + body, body, 12 + body, 0, 4 + body);
        limb(LEG, legY - atY, legZ - atZ, Math.max(legBack, 0), 2 + leg + 4 * Math.abs(CapeMotion.sin(legSide)), leg, 12 + (feet ? 1 : leg), 0, 3.9F + (feet ? 1 : leg));
        float s = armSide, c = (float) Math.sqrt(1 - s * s);
        limb(ARM, armY - atY, -atZ, Math.max(armBack, 0), (2 + arm) * (c + s), 2 + arm, 10 + arm, 4 - arm, 8 + arm);
        shoulderY = armY - atY - topY;
        shoulderZ = topZ - atZ;
        boots = thick[LEG] + (feet ? 1 - leg : 0);
        this.seat = seat;
        this.lean = lean;
        floor = 13.4F + LAYER - atY;
        crown = sees;
        headY = neckY + hat * pc - (4 + hat) * ps - atY;
        headZ = deep - atZ;
    }

    private float shoulders, bent, turned, armY, arms, fore, topY, topZ, aside, legY, legZ, legs;
    private int worn;
    private float same = -1, samePace, samePush;
    private boolean sits, sees;

    /** The player as drawn, one part after the other: first the body (its height, how far it leans and how far it is turned as an arm strikes), then {@link #arm}, {@link #leg}, {@link #head}. {@code pushed}: {@link CapeMotion#pushed}. */
    public void body(float y, float xRot, float yRot, int wears, boolean seat, float pushed) {
        shoulders = y;
        bent = xRot;
        turned = yRot;
        worn = wears;
        sits = seat;
        arms = legs = -9;
        aside = 0;
        fore = pushed;
        topY = topZ = 0;
    }

    public void arm(float y, float xRot, float yRot, float zRot) {
        point(xRot, yRot, zRot);
        armY = y;
        float wide = (worn & CHEST) != 0 ? 3 : 2 + LAYER, sin = CapeMotion.sin(turned), cos = CapeMotion.cos(turned);
        // its own depth and width, as they stand in the frame of the shoulders
        float deepY = cx * sy * sz - sx * cz, deepZ = (cx * sy * cz + sx * sz) * sin + cx * cy * cos, wideY = cy * sz, wideZ = cy * cz * sin - sy * cos;
        if (down > 0 && out > 0) {
            arms = Math.max(arms, (float) Math.atan2(out, down));
            aside = Math.max(aside, Math.min(Math.abs(wideZ), 0.7F));
        }
        // how far its upper end comes out of the shoulder, as it is lifted forwards, to the side or up
        float across = wide - 1 + 2 * Math.max(1 - Math.abs(down), 0), top = Math.max(-out, 0) * wide + Math.abs(deepZ) * wide + Math.abs(wideZ) * across;
        fore = Math.max(fore, top - wide);
        if (top < topZ || top < wide + 0.01F) return;
        topZ = top;
        topY = (out < 0 ? wide * down : 0) - Math.copySign(wide, deepZ) * deepY - Math.copySign(across, wideZ) * wideY;
    }

    public void leg(float y, float z, float xRot, float yRot, float zRot) {
        legY = y;
        legZ = z;
        point(xRot, yRot, zRot);
        if (down > 0 && out > 0) legs = Math.max(legs, (float) Math.atan2(out, down));
    }

    public void head(float y, float xRot, float yRot) {
        sees = true;
        pose(shoulders, bent, armY, arms, aside, topY, topZ, fore, legY, legZ, legs, turned, y, xRot, yRot - turned, worn, sits);
    }

    /** Where a limb with these three turns points, seen from the shoulders: {@link #down} and {@link #out} of the back. */
    private void point(float xRot, float yRot, float zRot) {
        sx = CapeMotion.sin(xRot);
        cx = CapeMotion.cos(xRot);
        sy = CapeMotion.sin(yRot);
        cy = CapeMotion.cos(yRot);
        sz = CapeMotion.sin(zRot);
        cz = CapeMotion.cos(zRot);
        down = sx * sy * sz + cx * cz;
        out = (sx * sy * cz - cx * sz) * CapeMotion.sin(turned) + sx * cy * CapeMotion.cos(turned);
    }

    private float sx, cx, sy, cy, sz, cz, down, out;

    /** The same from what the simulation knows of a tick: the limbs as far back as they swing in this pace, so that the cape rests on their swing and is not kicked by every step. */
    void swing(float lean, float pace, float swim, int wears, boolean seat, boolean strikes, float pushed) {
        float all = lean + 8 * swim + 32 * wears + (seat ? 1024 : 0) + (strikes ? 2048 : 0);
        if (all == same && Math.abs(pace - samePace) < 0.0005F && Math.abs(pushed - samePush) < 0.0005F) return; // as in the step before
        same = all;
        samePace = pace;
        samePush = pushed;
        boolean sneaks = lean > 0;
        float step = seat ? 0 : Math.min(pace, 1) * (1 - swim);
        sees = false;
        pose(sneaks ? 3.2F : 0, lean, sneaks ? 5.2F : 2, step + (sneaks ? 0.4F : 0) + 0.05F + (strikes ? 0.2F : 0), 0, 0, 0, pushed, sneaks ? 12.2F : 12, sneaks ? 4 : 0, 1.4F * step + 0.3F * swim, strikes ? 0.2F : 0, sneaks ? 4.2F : 0, 0, 0, wears, seat);
    }
}
