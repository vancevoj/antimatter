package rip.antimatter.terrain;

import java.util.Arrays;

/**
 * Finds the sections that can be seen: from the camera's section through open sides into the next ones, never back towards the camera, and
 * only inside the view. The first path to each section decides which sides it can leave through, in game order.
 */
public final class Walk {
    /** D U N S W E, as in the game: which way each side leads. */
    private static final int[] DX = {0, 0, 0, 0, -1, 1}, DY = {-1, 1, 0, 0, 0, 0}, DZ = {0, 0, -1, 1, 0, 0};
    /** Every way open. */
    public static final long OPEN = (1L << 36) - 1;

    private int sx, sy, sz, radius;
    private int[] stamp = new int[0], queue = new int[0];
    // The low six bits forbid backtracking. The high bits give the incoming side plus one (zero for a root).
    private short[] path = new short[0];
    private int now;
    /** Found sections as x + sizeX * (y + sizeY * z) of the ring they are stored in, near ones first. */
    public int[] found = new int[0];
    public int count;

    /** Planes of the view, relative to the camera: a*x + b*y + c*z + d >= 0 inside. */
    private final float[] planes = new float[24];

    /** What a section lets through: bit from + 6 * to. Asked once per section and search. */
    public interface Sections { long open(int index); }

    public void size(int x, int y, int z, int radius) {
        this.radius = radius;
        if (x == sx && y == sy && z == sz) return;
        sx = x;
        sy = y;
        sz = z;
        int n = x * y * z;
        stamp = new int[n];
        path = new short[n];
        queue = new int[n * 3];
        found = new int[n];
        now = 0;
    }

    /** clip = projection * model view, column by column. */
    public void view(float[] clip) {
        for (int i = 0; i < 6; i++) {
            int row = i >> 1;
            float s = (i & 1) == 0 ? 1 : -1;
            for (int k = 0; k < 4; k++) planes[i * 4 + k] = clip[k * 4 + 3] + s * clip[k * 4 + row];
            float l = (float) Math.sqrt(planes[i * 4] * planes[i * 4] + planes[i * 4 + 1] * planes[i * 4 + 1] + planes[i * 4 + 2] * planes[i * 4 + 2]);
            for (int k = 0; k < 4; k++) planes[i * 4 + k] /= l;
        }
    }

    /** Whether any of a cube of 16 blocks, given by its low corner relative to the camera, can be inside the view. */
    public boolean fast = true;

    public boolean seen(float x, float y, float z) {
        if (!fast) {
            for (int i=0; i<24; i+=4) {
                boolean inside=false;
                for (int k=0; k<8; k++) {
                    float distance = planes[i]*((k&1)!=0 ? x+16 : x) + planes[i+1]*((k&2)!=0 ? y+16 : y)
                            + planes[i+2]*((k&4)!=0 ? z+16 : z) + planes[i+3];
                    if (distance >= -.001f) { inside=true; break; }
                }
                if (!inside) return false;
            }
            return true;
        }
        float[] p = planes;
        for (int i = 0; i < 24; i += 4) {
            float a = p[i], b = p[i + 1], c = p[i + 2];
            if (a * (a > 0 ? x + 16 : x) + b * (b > 0 ? y + 16 : y) + c * (c > 0 ? z + 16 : z) + p[i + 3] < -.001f) return false;
        }
        return true;
    }

    private static int wrap(int v, int n) {
        int r = v % n;
        return r < 0 ? r + n : r;
    }

    /**
     * cx, cy, cz: the camera's section. fx, fy, fz: the low corner of that section relative to the camera. through: follow only open sides.
     * firstOnly: the camera is shut in, so there is nothing but its own section.
     */
    public void search(Sections sections, int cx, int cy, int cz, float fx, float fy, float fz, boolean through, boolean firstOnly,
                       double gridX, double gridZ) {
        // The ring is positioned at floor(camera) - 8, with its upper edge excluded.
        // Exactly on a chunk boundary the far slot wraps to the other end. Keep the
        // distance test in logical coordinates, then test visibility at the actual slot.
        int shiftX = (((int) Math.floor(gridX) - 1) >> 4) - cx;
        int shiftZ = (((int) Math.floor(gridZ) - 1) >> 4) - cz;
        int lowX = shiftX - radius, highX = shiftX + radius;
        int lowZ = shiftZ - radius, highZ = shiftZ + radius;
        if (++now == Integer.MAX_VALUE) {
            Arrays.fill(stamp, 0);
            now = 1;
        }
        count = 0;
        int head = 0, tail = 0;
        int[] q = queue;
        boolean inside = cy >= 0 && cy < sy;
        if (inside) {
            int i = wrap(cx, sx) + sx * (cy + sy * wrap(cz, sz));
            stamp[i] = now;
            path[i] = 0;
            q[tail++] = i;
            q[tail++] = 0;
            q[tail++] = cy << 16 | 0;
            if (firstOnly) {
                found[count++] = i;
                return;
            }
        } else { // above or below the world: everything on that end is a beginning
            int y = cy < 0 ? 0 : sy - 1;
            for (int dx = lowX; dx <= highX; dx++) for (int dz = lowZ; dz <= highZ; dz++) {
                if (!seen(fx + dx * 16, fy + (y - cy) * 16, fz + dz * 16)) continue;
                int i = wrap(cx + dx, sx) + sx * (y + sy * wrap(cz + dz, sz));
                stamp[i] = now;
                path[i] = 0;
                q[tail++] = i;
                q[tail++] = dx;
                q[tail++] = y << 16 | dz & 65535;
            }
        }
        while (head < tail) {
            int i = q[head], dx = q[head + 1], dz = (short) q[head + 2], y = q[head + 2] >> 16;
            head += 3;
            found[count++] = i;
            int route = path[i], entry = (route >> 6) - 1;
            long open = through && entry >= 0 ? sections.open(i) : OPEN;
            for (int f = 0; f < 6; f++) {
                if (through && ((route & 1 << f) != 0 || entry >= 0 && (open & 1L << entry + 6 * f) == 0)) continue;
                int nx = dx + DX[f], ny = y + DY[f], nz = dz + DZ[f];
                if (ny < 0 || ny >= sy || nx > radius || nx < -radius || nz > radius || nz < -radius) continue;
                int j = wrap(cx + nx, sx) + sx * (ny + sy * wrap(cz + nz, sz));
                if (stamp[j] == now) continue;
                stamp[j] = now;
                if (nx < lowX) nx += sx;
                else if (nx > highX) nx -= sx;
                if (nz < lowZ) nz += sz;
                else if (nz > highZ) nz -= sz;
                if (!seen(fx + nx * 16, fy + (ny - cy) * 16, fz + nz * 16)) continue;
                int back = f ^ 1;
                path[j] = (short) ((back + 1) << 6 | (route & 63) | 1 << back);
                q[tail++] = j;
                q[tail++] = nx;
                q[tail++] = ny << 16 | nz & 65535;
            }
        }
    }
}
