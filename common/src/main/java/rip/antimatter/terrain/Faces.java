package rip.antimatter.terrain;

/**
 * Sorts the faces of a piece of land by the side they show: west, down, north, any, east, up, south. Sides that look away from the
 * camera are then left out as a whole. The order inside a side stays, so faces in the same place still cover each other the same way.
 */
public final class Faces {
    public static final int WEST = 0, DOWN = 1, NORTH = 2, ANY = 3, EAST = 4, UP = 5, SOUTH = 6, SIDES = 7;

    private Faces() {
    }

    /** What is known about a sorted piece. */
    public static final class Sides {
        /** Vertices per side, in the order above. */
        public final int[] count = new int[SIDES];
        /** The place along its axis the camera has to be beyond to see anything of a side: the lowest for east, up, south, the highest for the others. */
        public final float[] edge = new float[SIDES];
        /** Optional pairs of start vertex with side in the low three bits, then end vertex. */
        int[] spans;
        int length;
        float[] planes;
    }

    /** Keep the original order at equal depth. Only consecutive faces can be skipped together. */
    public static Sides ordered(int[] v, int ints, int size) {
        int face = size * 4, faces = ints / face;
        Sides s = null;
        int k = ANY, start = 0;
        float edge = 0;
        for (int i = 0; i <= faces; i++) {
            int next = i == faces ? ANY : side(v, i * face, size);
            if (next != k) {
                // Short spans would cost a draw for less than a handful of faces.
                if (k != ANY && (i - start >= 8 || start == 0 && i == faces)) {
                    if (s == null) {
                        s = new Sides();
                        s.spans = new int[16];
                        for (int j = 0; j < SIDES; j++) s.edge[j] = j < ANY ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
                    }
                    if (s.length == s.spans.length) s.spans = java.util.Arrays.copyOf(s.spans, s.length * 2);
                    s.spans[s.length++] = start * 4 << 3 | k;
                    s.spans[s.length++] = i * 4;
                    s.edge[k] = k < ANY ? Math.max(s.edge[k], edge) : Math.min(s.edge[k], edge);
                }
                k = next;
                start = i;
                edge = k < ANY ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
            }
            if (k != ANY) {
                float p = f(v[i * face + (k == WEST || k == EAST ? 0 : k == DOWN || k == UP ? 1 : 2)]);
                edge = k < ANY ? Math.max(edge, p) : Math.min(edge, p);
            }
        }
        return s;
    }

    /** Include only planar, convex oblique quads with two unambiguous windings. */
    public static Sides bands(int[] data,int ints,int n,Sides original) {
        int step=n*4, cursor=0, used=0;
        int[] ranges=null;
        float[] planes=null;
        for (int a=0;a<ints;a+=step) {
            if (side(data,a,n)!=ANY) continue;
            double x=f(data[a]), y=f(data[a+1]), z=f(data[a+2]);
            double ax=f(data[a+n])-x, ay=f(data[a+n+1])-y, az=f(data[a+n+2])-z;
            double bx=f(data[a+2*n])-x, by=f(data[a+2*n+1])-y, bz=f(data[a+2*n+2])-z;
            double cx=f(data[a+3*n])-x, cy=f(data[a+3*n+1])-y, cz=f(data[a+3*n+2])-z;
            double u=ay*bz-az*by, v=az*bx-ax*bz, w=ax*by-ay*bx;
            double d=Math.sqrt(u*u+v*v+w*w);
            if (!(d>0.00001) || Math.abs(u*cx+v*cy+w*cz)>1e-8*d) continue;
            double q=u*(by*cz-bz*cy)+v*(bz*cx-bx*cz)+w*(bx*cy-by*cx);
            if (q<1e-8) continue;
            if (ranges==null) {
                ranges=new int[(ints/step)*2];
                planes=new float[(ints/step)*4];
            }
            int start=a/n;
            while (original!=null && cursor<original.length && (original.spans[cursor]>>>3)<start) {
                ranges[used++]=original.spans[cursor++];
                ranges[used++]=original.spans[cursor++];
            }
            planes[2*used]=(float)(u/d);
            planes[2*used+1]=(float)(v/d);
            planes[2*used+2]=(float)(w/d);
            planes[2*used+3]=(float)((x*u+y*v+z*w)/d);
            ranges[used++]=start<<3|7;
            ranges[used++]=start+4;
        }
        if (used==0) return original;
        if (original==null) original=new Sides();
        while(cursor<original.length) ranges[used++]=original.spans[cursor++];
        original.spans=java.util.Arrays.copyOf(ranges,used);
        original.planes=java.util.Arrays.copyOf(planes,used*2);
        original.length=used;
        return original;
    }

    /** v: vertices of size ints (position first), four per face. Sorted in place; space needs as much room as v has. */
    public static Sides sort(int[] v, int ints, int size, int[] space) {
        Sides s = new Sides();
        int face = size * 4, faces = ints / face;
        byte[] side = new byte[faces];
        for (int k = 0; k < SIDES; k++) s.edge[k] = k < ANY ? Float.NEGATIVE_INFINITY : Float.POSITIVE_INFINITY;
        boolean sorted = true;
        int before = 0;
        for (int i = 0; i < faces; i++) {
            int k = side(v, i * face, size);
            side[i] = (byte) k;
            s.count[k] += 4;
            sorted &= k >= before;
            before = k;
            if (k != ANY) {
                float p = Float.intBitsToFloat(v[i * face + (k == WEST || k == EAST ? 0 : k == DOWN || k == UP ? 1 : 2)]);
                s.edge[k] = k < ANY ? Math.max(s.edge[k], p) : Math.min(s.edge[k], p);
            }
        }
        if (sorted) return s;
        System.arraycopy(v, 0, space, 0, faces * face);
        int[] at = new int[SIDES];
        for (int k = 1; k < SIDES; k++) at[k] = at[k - 1] + s.count[k - 1] * size;
        for (int i = 0; i < faces; i++) {
            int k = side[i];
            System.arraycopy(space, i * face, v, at[k], face);
            at[k] += face;
        }
        return s;
    }

    private static int side(int[] v, int o, int n) {
        for (int a = 0; a < 3; a++) {
            int p = v[o + a];
            if (v[o + n + a] != p || v[o + n * 2 + a] != p || v[o + n * 3 + a] != p) continue;
            // flat along this axis: which way it looks follows from the order of its corners (diagonals, so that a corner used twice does no harm)
            int b = (a + 1) % 3, c = (a + 2) % 3;
            float b0 = f(v[o + n * 2 + b]) - f(v[o + b]), c0 = f(v[o + n * 2 + c]) - f(v[o + c]), b1 = f(v[o + n * 3 + b]) - f(v[o + n + b]), c1 = f(v[o + n * 3 + c]) - f(v[o + n + c]);
            float x = b0 * c1 - c0 * b1;
            if (x == 0) return ANY;
            // a face whose two halves turn different ways is seen from both sides
            float x0 = f(v[o + n + b]) - f(v[o + b]), y0 = f(v[o + n + c]) - f(v[o + c]), h0 = x0 * c0 - y0 * b0;
            float x1 = f(v[o + n * 3 + b]) - f(v[o + b]), y1 = f(v[o + n * 3 + c]) - f(v[o + c]), h1 = b0 * y1 - c0 * x1;
            if (h0 * x < 0 || h1 * x < 0) return ANY;
            return x > 0 ? (a == 0 ? EAST : a == 1 ? UP : SOUTH) : a == 0 ? WEST : a == 1 ? DOWN : NORTH;
        }
        return ANY;
    }

    private static float f(int bits) { return Float.intBitsToFloat(bits); }

    /** Whether a side of a piece can be seen from x, y, z (in the same space as its vertices). */
    public static boolean seen(Sides s, int side, float x, float y, float z) {
        switch (side) {
            case WEST: return x < s.edge[WEST];
            case DOWN: return y < s.edge[DOWN];
            case NORTH: return z < s.edge[NORTH];
            case EAST: return x > s.edge[EAST];
            case UP: return y > s.edge[UP];
            case SOUTH: return z > s.edge[SOUTH];
            default: return true;
        }
    }
}
