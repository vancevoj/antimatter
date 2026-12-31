package ee.vance.antimatter.capes;

/**
 * Untrusted designs contain only a fixed RGBA grid: 16x16 (classic) or 32x32 (32 pixel capes). A 32x32 grid can be
 * followed by an inside of its own, 20x32 as seen from in front of it; without one the inside mirrors the outside.
 * No image decoder or remote asset paths. A 32x32 grid becomes a 128x64 cape texture; the cape model's
 * texture coordinates are relative, so it renders at double resolution.
 */
final class CapePixels {
    /** The longest design: a 32x32 grid and an inside. */
    static final int MOST = 32 * 32 * 4 + 20 * 32 * 4;
    private static final int[] INSIDE = {14, 15, 10, 9, 8, 7, 6, 5, 0, 1};

    /** 1 for a 16x16 grid, 2 for a 32x32 grid, 0 for anything else. */
    static int scale(byte[] rgba) {
        if (rgba == null) return 0;
        int n = rgba.length == 16 * 16 * 4 ? 1 : rgba.length == 32 * 32 * 4 || rgba.length == MOST ? 2 : 0;
        if (n == 0) return 0;
        for (int i = 3; i < rgba.length; i += 4) if (rgba[i] != 0 && rgba[i] != -1) return 0;
        return n;
    }

    static boolean valid(byte[] rgba) {
        return scale(rgba) != 0;
    }

    private static int abgr(byte[] rgba, int size, int x, int y) {
        return abgr(rgba, (size * y + x) * 4);
    }

    private static int abgr(byte[] rgba, int i) {
        return (rgba[i] & 255) | (rgba[i + 1] & 255) << 8 | (rgba[i + 2] & 255) << 16 | rgba[i + 3] << 24;
    }

    /** Texture width of the atlas built from this grid: 64 or 128. */
    static int width(byte[] rgba) {
        return 64 * scale(rgba);
    }

    static int[] atlas(byte[] rgba) {
        int n = scale(rgba);
        if (n == 0) throw new IllegalArgumentException("Invalid cape grid");
        int g = 16 * n, w = 64 * n;
        int[] out = new int[w * 32 * n];
        boolean own = rgba.length == MOST;
        for (int y = 0; y < g; y++) {
            int row = (y + n) * w;
            for (int x = 0; x < 12 * n; x++) out[row + x] = abgr(rgba, g, x + 2 * n, y);
            if (own) {
                for (int x = 0; x < 20; x++) out[row + 24 + x] = abgr(rgba, 32 * 32 * 4 + (20 * y + x) * 4);
                continue;
            }
            // The inside reads mirrored columns; within each doubled column the two pixels swap too.
            for (int k = 0; k < 10; k++)
                for (int j = 0; j < n; j++) out[row + 12 * n + k * n + j] = abgr(rgba, g, n * INSIDE[k] + (n == 2 ? 1 - j : 0), y);
        }
        for (int r = 0; r < n; r++) {
            for (int x = 0; x < 10 * n; x++) {
                out[r * w + n + x] = abgr(rgba, g, 3 * n + x, r);
                out[r * w + 11 * n + x] = abgr(rgba, g, 3 * n + x, g - n + r);
            }
        }
        return out;
    }
}
