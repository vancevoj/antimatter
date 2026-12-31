package ee.vance.antimatter.capes;

/**
 * How one player's cape hangs ({@code cosmetics.capePhysics}): {@link CapeCloth} moved by its weight and the air. It is
 * thin cloth with some heft and a heavier hem. Every movement begins at the shoulders and reaches the lower end last,
 * and the air holds it: it dies away there instead of swinging on. The links hang together in two chains, one of bends
 * and one of turns, which are solved as a whole in every step, so nothing can tremble or run away.
 *
 * <p>Time goes in steps of a quarter tick, and what is drawn lies between the last two: the same at every frame rate.
 * The game knows a whole tick's movement when it draws the first frame of it, so nothing comes late.
 *
 * <p>Lengths are pixels of the player's model, x to its left arm, y down and z out of its back, from where the cape is
 * fixed. Angles are radians. Knows nothing of the game (CapeMotionTest).
 */
public final class CapeMotion {
    public static final int LINKS = CapeCloth.LINKS;
    static final int STEPS = 4;
    private static final float DT = 0.05F / STEPS, PER_SECOND = 20, PI = (float) Math.PI;
    /** At most this many steps in one frame: after a hitch the cape goes on where it was. Not seen for longer than AWAY, it hangs at rest. */
    private static final int LATE = 2 * STEPS, AWAY = STEPS * 20;
    private static final float REST = 0.10F, SMOOTH = 0.2F, HEM = 1;

    /** How fast the slowest movement of the cloth is (radians a second), and how much the air damps it: 1 would come to rest without swinging past. */
    private static final float SPEED = 7, DAMPING = 0.9F, SWING = SPEED * SPEED, CALM = 2 * DAMPING * SPEED;
    /** The wind's grip against the weight, from the front and from below. How much the turning throws it out. */
    private static final float AIR = 0.042F, BILLOW = 0.9F, ROUND = 0.003F;
    /** A turn of the body faster than this (radians a second) takes the cloth along more and more. The most it is turned at the end. */
    private static final float QUICKEST = 30, TURNED = rad(54);
    /** How much a wind from the side does, how far to the side the whole hangs at most, and the ripple at the lower end in a sprint. */
    private static final float GUST = 0.21F, ASIDE = rad(18), RIPPLE = rad(8);
    /** The chain of bends in the air and in water, and the chain of turns, see {@link #chain}. */
    private static final float[] HANG = chain(SPEED, DAMPING, true), SOAK = chain(SPEED * 0.5F, DAMPING * 1.3F, true), TWINE = chain(SPEED, 1.1F, false); // turned further than any other movement goes, so held more

    private final CapeCloth cloth = new CapeCloth();
    private final CapeBody body = new CapeBody();
    /** One step before, how fast it changes, and in one step how far every link is off its place. */
    private final float[] oldTurn = new float[LINKS], goLift = new float[LINKS], goTurn = new float[LINKS], off = new float[LINKS];
    private float oldSide, goSide, push, oldPush;
    /** The lift with the ripple in it, now and one step before. */
    private final float[] shown = new float[LINKS], oldShown = new float[LINKS];
    /** The player's smoothed movement in blocks a second. */
    private float vx, vy, vz, hold, strike, blow, breath, flow, drift;
    /** The step that {@link #cloth} stands for, and the tick the numbers below belong to. */
    private long time = Long.MIN_VALUE, tick = Long.MIN_VALUE;

    private float dx, dy, dz, yawFrom, yawTo, lean, tilt, pace, paceFrom, swim;
    private int wears;
    private boolean water, seat, strikes;

    /** What {@link #sample} found: the lift of every link, how far it is turned at its lower end, how far the whole hangs to the side. */
    public final float[] bend = new float[LINKS], twist = new float[LINKS];
    public float sway;
    /** How far the swing of the arms pushes the cape off the shoulders (pixels). */
    public float pushed;
    /** How far out it is fixed from where the game does, without a look at the limbs. */
    float fixed;

    /** How strong the two waves of the ripple are at every link and how far behind the shoulders. */
    private static final float[] RIPPLES = ripples();

    private static float[] ripples() {
        float[] r = new float[LINKS * 4];
        for (int i = 0; i < LINKS; i++) {
            float s = (i + 1F) / LINKS;
            r[i * 4] = s * s * cos(3.6F * s);
            r[i * 4 + 1] = s * s * sin(3.6F * s);
            r[i * 4 + 2] = s * s * cos(2.4F * s);
            r[i * 4 + 3] = s * s * sin(2.4F * s);
        }
        return r;
    }

    private static float rad(float degrees) {
        return degrees * (float) (Math.PI / 180);
    }

    /**
     * What holds eight links together, for {@link #solve}: per link how much the one above, itself and the one below pull,
     * then the same solved for one step. The weight that hangs below a link pulls it straight, so the upper ones give
     * little and the last one much. {@code speed}: of the slowest movement (radians a second), {@code damping}: 1 comes to
     * rest without swinging past; every faster movement is damped more than the slowest.
     */
    private static float[] chain(float speed, float damping, boolean bends) {
        float[] m = new float[LINKS * 6];
        float weight = speed * speed / (bends ? 0.263F : 0.227F), cloth = 0.35F * weight, slow = 1.1F * damping * speed, inner = 0.9F * damping / speed, held = 0;
        for (int i = 0; i < LINKS; i++) {
            float below = LINKS - 1 - i + HEM, next = i == LINKS - 1 ? 0 : weight * below + cloth, above, own;
            if (bends) {
                above = i == 0 ? cloth : weight * (below + 2) + cloth;
                own = i == 0 ? -(weight * (below + 1) + 2 * cloth) : -(2 * weight * (below + 1) + (i == LINKS - 1 ? 1 : 2) * cloth);
            } else {
                above = weight * (below + 1) + cloth;
                own = -(above + next);
            }
            float part = DT * (DT + inner), pivot = 1 + DT * slow - part * own + (i == 0 ? 0 : part * above * held);
            held = -part * next / pivot;
            m[i * 6] = above;
            m[i * 6 + 1] = own;
            m[i * 6 + 2] = next;
            m[i * 6 + 3] = part * above;
            m[i * 6 + 4] = 1 / pivot;
            m[i * 6 + 5] = held;
        }
        return m;
    }

    /** One step of a chain: from how far every link is off its place ({@code top}: the shoulders, which go at {@code topGo}) to its new speed. */
    private static void solve(float[] m, float[] off, float[] go, float top, float topGo) {
        float above = top, done = topGo;
        for (int i = 0; i < LINKS; i++) {
            int k = i * 6;
            float own = off[i], next = i < LINKS - 1 ? off[i + 1] : 0;
            go[i] = done = (go[i] + DT * (m[k] * above + m[k + 1] * own + m[k + 2] * next) + m[k + 3] * done) * m[k + 4];
            above = own;
        }
        for (int i = LINKS - 2; i >= 0; i--) go[i] -= m[i * 6 + 5] * go[i + 1];
    }

    /** Somebody lies on it: flat against the back. Afterwards it starts at rest. */
    public void flat() {
        time = tick = Long.MIN_VALUE;
        for (int i = 0; i < LINKS; i++) bend[i] = twist[i] = 0;
        sway = pushed = fixed = 0;
    }

    /**
     * What the game says about the tick that is drawn now, on every frame: how far the player moves in it (blocks) and
     * turns (degrees), how far the back leans forward, how far the whole body lies (swimming: -90 degrees), how far the
     * limbs swing, the armour ({@link CapeBody}), and whether an arm strikes. Read once per tick; the steps still open in
     * the last one come first.
     */
    public void tick(long now, float dx, float dy, float dz, float yawFrom, float yawTo, float lean, float tilt, int wears,
                     float paceFrom, float pace, float swim, boolean water, boolean seat, boolean strikes) {
        if (now == tick + 1 && time != Long.MIN_VALUE) run(now * STEPS);
        this.lean = lean;
        this.wears = wears;
        this.seat = seat;
        this.strikes = strikes;
        if (now == tick) return;
        boolean far = dx * dx + dz * dz > 9 || Math.abs(dy) > 5; // no movement but a teleport
        if (far || time == Long.MIN_VALUE || now < tick || now * STEPS - time > AWAY) rest(now * STEPS);
        tick = now;
        this.dx = far ? 0 : dx * PER_SECOND;
        this.dy = far ? 0 : dy * PER_SECOND;
        this.dz = far ? 0 : dz * PER_SECOND;
        this.yawFrom = yawFrom;
        this.yawTo = yawFrom + wrap(yawTo - yawFrom);
        this.tilt = tilt;
        this.paceFrom = paceFrom;
        this.pace = pace;
        this.swim = swim;
        this.water = water;
    }

    private static float wrap(float degrees) {
        float d = degrees % 360;
        return d >= 180 ? d - 360 : d < -180 ? d + 360 : d;
    }

    /** Hangs at rest, whatever happens around it. */
    private void rest(long at) {
        time = at;
        vx = vy = vz = hold = strike = blow = goSide = push = cloth.side = 0;
        for (int i = 0; i < LINKS; i++) {
            cloth.lift[i] = Math.max(lean, REST);
            goLift[i] = cloth.turn[i] = goTurn[i] = 0;
        }
        body.swing(lean, 0, swim, wears, seat, false, 0);
        cloth.hold(body, goLift, CapeCloth.GAP);
        System.arraycopy(cloth.lift, 0, shown, 0, LINKS);
        keep();
    }

    private void keep() {
        System.arraycopy(shown, 0, oldShown, 0, LINKS);
        System.arraycopy(cloth.turn, 0, oldTurn, 0, LINKS);
        oldSide = cloth.side;
        oldPush = push;
    }

    private void run(long to) {
        if (to - time > LATE) time = to - LATE;
        while (time < to) {
            time++;
            step(ee.vance.antimatter.plain.Old.clamp((time - tick * STEPS) / (float) STEPS, 0, 1));
        }
    }

    /** The shape at this part of the tick, into {@link #bend}, {@link #twist} and {@link #sway}. {@link CapeMesh} holds it clear of the limbs as they are drawn. */
    public void sample(float partial) {
        float at = ee.vance.antimatter.plain.Old.clamp(partial, 0, 0.9999F) * STEPS;
        int whole = (int) at;
        run(tick * STEPS + whole + 1);
        float f = time > tick * STEPS + whole + 1 ? 1 : at - whole;
        for (int i = 0; i < LINKS; i++) {
            bend[i] = oldShown[i] + (shown[i] - oldShown[i]) * f;
            twist[i] = oldTurn[i] + (cloth.turn[i] - oldTurn[i]) * f;
        }
        sway = oldSide + (cloth.side - oldSide) * f;
        pushed = oldPush + (push - oldPush) * f;
        fixed = body.extra + cloth.spare;
    }

    private void step(float part) {
        keep();
        float yaw = rad(yawFrom + (yawTo - yawFrom) * part), sin = sin(yaw), cos = cos(yaw), flat = cos(tilt), lying = sin(tilt);
        vx += (dx - vx) * SMOOTH;
        vy += (dy - vy) * SMOOTH;
        vz += (dz - vz) * SMOOTH;
        // the wind along the cape's own axes: sideways, down the back, out of the back
        float back = vx * sin - vz * cos, windX = -(vx * cos + vz * sin), windY = vy * flat + back * lying, windZ = vy * lying - back * flat;
        if (windY < 0) windY /= 1 - windY / 4; // a fall opens a cape, it does not blow it over the head
        float wind = (float) Math.sqrt(windX * windX + windY * windY + windZ * windZ);

        // The body turns and the cloth stays in the air. A very fast turn takes it along.
        float spin = rad(yawTo - yawFrom) * PER_SECOND, late = spin / (1 + Math.abs(spin) / QUICKEST), along = spin - late;
        // wind from the side turns what is lifted until it trails behind the player
        float trail = 0.10F * wind * DT, trailX = windX * trail, trailZ = Math.max(windZ, 0) * trail;
        for (int i = 0; i < LINKS; i++) {
            off[i] = cloth.turn[i] - DT * late * (cloth.wayY[i] * flat + cloth.wayZ[i] * lying);
            goTurn[i] += (trailX * cloth.faceZ[i] - trailZ * cloth.faceX[i]) * (i + 1);
        }
        solve(TWINE, off, goTurn, 0, late);
        float above = 0, each = TURNED / LINKS * 1.12F;
        for (int i = 0; i < LINKS; i++) {
            float t = off[i] + DT * goTurn[i], to = ee.vance.antimatter.plain.Old.clamp(ee.vance.antimatter.plain.Old.clamp(t, above - each, above + each), -TURNED, TURNED);
            if (to != t) goTurn[i] = (to - off[i]) / DT;
            cloth.turn[i] = above = to;
        }

        // Weight and wind together say where the cloth would like to hang; what swings round is thrown out
        breath += DT;
        if (breath > 20 * PI) breath -= 20 * PI;
        float weight = water ? 0.35F : 1, grip = AIR * wind, still = 0.007F * sin(breath * 1.3F) + 0.004F * sin(breath * 0.7F + 1);
        float pullX = grip * windX, pullY = weight * flat + grip * windY, pullZ = weight * (lying + REST * flat) + grip * windZ + still + Math.max(-windY, 0) * BILLOW;
        for (int i = 0; i < LINKS; i++) {
            float round = goTurn[i] + along, fly = ROUND * round * round, px = pullX + fly * cloth.x[i], pz = pullZ + fly * (cloth.z[i] + 5);
            off[i] = -arc(px * cloth.faceX[i] + pullY * cloth.faceY[i] + pz * cloth.faceZ[i], px * cloth.wayX[i] + pullY * cloth.wayY[i] + pz * cloth.wayZ[i]);
        }
        solve(water ? SOAK : HANG, off, goLift, lean + REST - cloth.lift[0] + off[0], 0);
        for (int i = 0; i < LINKS; i++) cloth.lift[i] += DT * goLift[i];

        // the whole swings from the shoulders: the side wind, and the wind of the turn a little behind the middle
        float beside = (windX - spin * (5 + cloth.z[LINKS / 2]) / 16) * GUST, to = -beside / (1 + Math.abs(beside) / ASIDE);
        goSide = (goSide + DT * SWING * (to - cloth.side)) / (1 + DT * (CALM + DT * SWING));
        cloth.side += DT * goSide;

        // it rests on the whole swing of the limbs and sinks slowly when they stop
        float swings = paceFrom + (pace - paceFrom) * part;
        hold = Math.max(swings, hold - hold * DT * 5);
        strike = strikes ? 1 : Math.max(strike - DT * 1.5F, 0);
        float out = CapeBody.shoulder(seat ? 0 : hold * (1 - swim), strike > 0, wears);
        push += (out - push) * DT * (out > push ? 16 : 3);
        body.swing(lean, hold, swim, wears, seat, strike > 0, push);
        cloth.hold(body, goLift, CapeCloth.GAP);

        // a slow ripple runs down in the wind, stronger towards the end, never twice the same
        blow += (Math.min(wind / 5.6F, 1.2F) - blow) * DT * 4;
        flow += DT * 6.1F;
        drift += DT * 3.7F;
        if (flow > 20 * PI) flow -= 20 * PI;
        if (drift > 20 * PI) drift -= 20 * PI;
        float high = blow * blow * RIPPLE * (0.75F + 0.25F * sin(0.3F * flow));
        float fast = high * 0.65F * sin(flow), fastOn = high * 0.65F * cos(flow), slow = high * 0.35F * sin(drift), slowOn = high * 0.35F * cos(drift);
        for (int i = 0; i < LINKS; i++) shown[i] = cloth.lift[i] + fast * RIPPLES[i * 4] - fastOn * RIPPLES[i * 4 + 1] + slow * RIPPLES[i * 4 + 2] - slowOn * RIPPLES[i * 4 + 3];
    }

    /** The angle between a pull and the cloth, from its parts across and along: exact when small, never more than a right angle. */
    private static float arc(float across, float along) {
        if (along <= 0) return Math.copySign(PI / 2, across);
        float s = across / (float) Math.sqrt(across * across + along * along);
        return s * (1 + s * s * (0.1667F + 0.404F * s * s));
    }

    /** Good to a millionth, and several times faster than the exact one: this runs for every cape in view. */
    static float sin(float x) {
        if (Math.abs(x) > PI) x -= 2 * PI * (float) Math.rint(x / (2 * PI));
        if (x > PI / 2) x = PI - x;
        else if (x < -PI / 2) x = -PI - x;
        float q = x * x;
        return x * (0.9999966F + q * (-0.16664824F + q * (0.00830629F - 0.00018363F * q)));
    }

    static float cos(float x) {
        return sin(x + PI / 2);
    }
}
