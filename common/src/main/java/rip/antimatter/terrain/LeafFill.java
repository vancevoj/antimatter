package rip.antimatter.terrain;

import java.util.BitSet;

/** Static depth illusion in transparent leaf texels. The packed red and blue channels use the same multiplier. */
final class LeafFill {
    private LeafFill() {}

    // Use only a real join directly behind the visible face. A one-block hedge stays thin.
    static int variant(int mask, int face, int x, int y, int z) {
        if ((mask & 1 << (face ^ 1)) == 0) return -1;
        int seed = x * 73428767 ^ y * 912271 ^ z * 438289 ^ face * 31;
        int pattern = (seed ^ seed >>> 8) & 1;
        return (Integer.bitCount(mask) >= 4 ? 2 : 0) + pattern;
    }

    static int pixel(int[] src, int side, int x, int y, int variant) {
        int front = src[y * side + x];
        if ((front >>> 24) != 0) return front;
        int scale = side / 16;
        boolean alternate = (variant & 1) != 0;
        int back = sample(src, side, x + (alternate ? 7 : 3) * scale, y + (alternate ? 3 : 5) * scale);
        if ((back >>> 24) == 255) return shade(back, 164);
        if (variant >= 2) {
            int deep = sample(src, side, x + (alternate ? 11 : 9) * scale, y + (alternate ? 8 : 11) * scale);
            if ((deep >>> 24) == 255) return shade(deep, 102);
        }
        return front;
    }

    private static int sample(int[] src, int side, int x, int y) {
        return src[(y % side) * side + x % side];
    }

    private static int shade(int abgr, int brightness) {
        int rb = ((abgr & 0xff00ff) * brightness >>> 8) & 0xff00ff;
        int g = ((abgr & 0x00ff00) * brightness >>> 8) & 0x00ff00;
        return 0xff000000 | rb | g;
    }

    /** Only unused, mip-aligned atlas tiles can hold a copy. Never move another sprite. */
    static final class Space {
        private final int columns, rows;
        private final BitSet taken;

        Space(int width, int height) {
            columns = width / 16;
            rows = height / 16;
            taken = new BitSet(columns * rows);
        }

        void occupy(int x, int y, int width, int height) {
            for (int row = y / 16; row < (y + height + 15) / 16; row++) {
                taken.set(row * columns + x / 16, row * columns + (x + width + 15) / 16);
            }
        }

        int take(int side) {
            int n = side / 16;
            search: for (int i = taken.nextClearBit(0); i < columns * rows; i = taken.nextClearBit(i + 1)) {
                if (i % columns + n > columns || i / columns + n > rows) continue;
                for (int r = 0; r < n; r++) {
                    int start = i + r * columns;
                    int used = taken.nextSetBit(start);
                    if (used >= 0 && used < start + n) continue search;
                }
                occupy(x(i), y(i), side, side);
                return i;
            }
            return -1;
        }

        int x(int i) { return i % columns * 16; }
        int y(int i) { return i / columns * 16; }
    }
}
