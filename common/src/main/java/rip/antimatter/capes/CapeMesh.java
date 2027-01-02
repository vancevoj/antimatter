package rip.antimatter.capes;

import rip.antimatter.early.Old;

/**
 * The bent cape as rows of pixels: ten wide, one thick, each row a box that shares its corners with the next, so there
 * is no gap on the outside of a bend and no overlap on the inside. The middle keeps its length, texture pixels keep
 * their size. One instance per thread that draws. Knows nothing of the game.
 */
public final class CapeMesh {
    /** Rows up close, at a few steps and further away: what fewer leave out is always well under a pixel of the screen. */
    public static final int NEAR = 16, MIDDLE = 8, FAR = 4;
    /** From here on (in blocks) a cape is the game's stiff one; on the last few blocks one shape goes over into the other. */
    public static final int END = 32;
    private static final int FADE = 7;
    /** Up to here (in blocks) a cape is held clear of the limbs in every single picture. Further away a pixel of the cape is two of the screen, and it lies on the swing of the limbs as the simulation knows it. */
    public static final int CLOSE = 20;

    /** Per edge between rows four corners (outside left, outside right, inside left, inside right as seen in the texture), and its directions out of the back and sideways. */
    public final float[] corner = new float[(NEAR + 1) * 12], facing = new float[(NEAR + 1) * 6];
    public int rows;
    private final CapeCloth cloth = new CapeCloth();

    public static int rows(double awaySquared) {
        return awaySquared < 4.5 * 4.5 ? NEAR : awaySquared < 12 * 12 ? MIDDLE : FAR;
    }

    /** How much of the game's own shape is in it at this distance. */
    public static float game(double awaySquared) {
        if (awaySquared <= (END - FADE) * (END - FADE)) return 0;
        float x = Math.min(((float) Math.sqrt(awaySquared) - (END - FADE)) / FADE, 1);
        return x * x * (3 - 2 * x);
    }

    /**
     * Lays out the rows of a cape that hangs as {@code cape} says, clear of the player as it is drawn right now
     * ({@code body}, null: far away, or nothing in the way). Drawn in a frame that is turned already ({@code turned}); it is fixed at
     * (0, y, z), and a little further out where the skin has its outer layer. {@code game} is how much of the game's own
     * stiff cape is in it (0 to 1), which has one lift and one sway for all rows.
     */
    public void shape(int rows, CapeMotion cape, CapeBody body, float turned, float y, float z, float game, float gameLift, float gameSway) {
        this.rows = rows;
        float own = 1 - game, h = 16F / rows;
        System.arraycopy(cape.bend, 0, cloth.lift, 0, CapeCloth.LINKS);
        System.arraycopy(cape.twist, 0, cloth.turn, 0, CapeCloth.LINKS);
        cloth.side = cape.sway;
        if (body != null) cloth.hold(body, null, CapeCloth.GAP + (rows >= NEAR ? 0.02F : rows >= MIDDLE ? 0.07F : 0.3F));
        float a = own * lift(0) + game * gameLift, side = own * cloth.side + game * gameSway, t = 0, sa = CapeMotion.sin(a - turned), ca = CapeMotion.cos(a - turned), ss = CapeMotion.sin(side), cs = CapeMotion.cos(side);
        float st = CapeMotion.sin(-game * gameSway), ct = CapeMotion.cos(-game * gameSway), dx = -ss, dy = cs * ca, dz = cs * sa;
        float wx = ct * cs, wy = ct * ss * ca + st * sa, wz = ct * ss * sa - st * ca, nx = st * cs, ny = st * ss * ca - ct * sa, nz = st * ss * sa + ct * ca;
        float cx = nx * 0.5F, cy = y + ny * 0.5F, cz = z + own * (body == null ? cape.fixed : body.extra + cloth.spare) + nz * 0.5F;
        for (int j = 0; j <= rows; j++) {
            int k = j * 12;
            for (int side_ = 0; side_ < 4; side_++, k += 3) {
                float w = (side_ & 1) == 0 ? -5 : 5, n = side_ < 2 ? 0.5F : -0.5F;
                corner[k] = cx + wx * w + nx * n;
                corner[k + 1] = cy + wy * w + ny * n;
                corner[k + 2] = cz + wz * w + nz * n;
            }
            k = j * 6;
            facing[k] = nx;
            facing[k + 1] = ny;
            facing[k + 2] = nz;
            facing[k + 3] = wx;
            facing[k + 4] = wy;
            facing[k + 5] = wz;
            if (j == rows) break;
            // bent across its width, then turned about its length
            float link = (j + 1F) * CapeCloth.LINKS / rows, b = own * lift(link) + game * gameLift, u = own * turn(link), ox = dx, oy = dy, oz = dz, mx = wx, my = wy, mz = wz;
            sa = CapeMotion.sin(b - a);
            ca = (float) Math.sqrt(1 - sa * sa);
            st = CapeMotion.sin(u - t);
            ct = (float) Math.sqrt(1 - st * st);
            a = b;
            t = u;
            dx = ca * ox + sa * nx;
            dy = ca * oy + sa * ny;
            dz = ca * oz + sa * nz;
            nx = ca * nx - sa * ox;
            ny = ca * ny - sa * oy;
            nz = ca * nz - sa * oz;
            wx = ct * mx - st * nx;
            wy = ct * my - st * ny;
            wz = ct * mz - st * nz;
            nx = ct * nx + st * mx;
            ny = ct * ny + st * my;
            nz = ct * nz + st * mz;
            // the next row lies so that both edges keep their length: across what the width has turned, and by so much nearer
            mx = wx - mx;
            my = wy - my;
            mz = wz - mz;
            ox += dx;
            oy += dy;
            oz += dz;
            float gone = mx * mx + my * my + mz * mz, skew = gone < 1e-9F ? 0 : (ox * mx + oy * my + oz * mz) / gone;
            ox -= skew * mx;
            oy -= skew * my;
            oz -= skew * mz;
            float step = (float) Math.sqrt(Math.max(h * h - 25 * gone, 0) / (ox * ox + oy * oy + oz * oz));
            cx += step * ox;
            cy += step * oy;
            cz += step * oz;
        }
    }

    /** Between the middles of two links the lift goes over evenly: a curve without corners. */
    private float lift(float link) {
        float x = Old.clamp(link - 0.5F, 0, CapeCloth.LINKS - 1.001F);
        int i = (int) x;
        return cloth.lift[i] + (cloth.lift[i + 1] - cloth.lift[i]) * (x - i);
    }

    /** How far it is turned there; the shoulders hold it straight. */
    private float turn(float link) {
        int i = Math.min((int) link, CapeCloth.LINKS - 1);
        float above = i == 0 ? 0 : cloth.turn[i - 1];
        return above + (cloth.turn[i] - above) * (link - i);
    }
}
