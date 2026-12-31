package ee.vance.antimatter.worldgen.noise;

/**
 * A block of points on which density functions are worked out, and the space for it. Values lie column after column (x, then z), a column from bottom
 * to top. Four kinds: the coarse points between which the game interpolates (one row = one height), the layers of cells of a chunk (only bounds, no
 * values; one row = one layer), the cells of one layer (only bounds; one row = one cell), and one of these cells (only values, of its blocks; it has
 * the number of its cell as its only row and reads the bounds of the grid before).
 */
final class Grid {
    static final int COARSE = 0, LAYERS = 1, CELLS = 2, CELL = 3;
    final int kind;
    /** Bounds per node and row: node * 64 + row. */
    final float[] low, high;
    /** For which rows a shared node holds bounds, and values. */
    final long[] bounded, done;
    /** Values of the shared nodes. */
    final float[][] shared;
    private float[][] spare;
    private int used;
    final int capacity;
    int nx, nz, columns, height, size, minX, minZ, minY, stepX, stepZ, stepY;
    /** The cell of the CELL kind: its place in the chunk; for the cells of a layer how many lie along z. */
    int cellX, cellZ, layer, deep;
    /** LAYERS only: the coarse values are not there yet, only their bounds. */
    boolean guess;
    Frame frame;

    Grid(int kind, int nodes, int capacity, Grid bounds) {
        this.kind = kind;
        this.capacity = capacity;
        this.low = bounds != null ? bounds.low : new float[nodes * 64];
        this.high = bounds != null ? bounds.high : new float[nodes * 64];
        this.bounded = new long[nodes];
        this.done = new long[nodes];
        this.shared = new float[nodes][];
        this.spare = new float[24][];
    }

    void place(int nx, int nz, int height, int minX, int minZ, int minY, int stepX, int stepZ, int stepY) {
        this.nx = nx;
        this.nz = nz;
        this.columns = nx * nz;
        this.height = height;
        this.size = this.columns * height;
        this.minX = minX;
        this.minZ = minZ;
        this.minY = minY;
        this.stepX = stepX;
        this.stepZ = stepZ;
        this.stepY = stepY;
    }

    void forget() {
        java.util.Arrays.fill(this.bounded, 0);
        java.util.Arrays.fill(this.done, 0);
        this.used = 0;
    }

    float[] take() {
        if (this.used == this.spare.length) this.spare = java.util.Arrays.copyOf(this.spare, this.used * 2);
        float[] a = this.spare[this.used];
        if (a == null) this.spare[this.used] = a = new float[this.capacity];
        this.used++;
        return a;
    }

    void back(int count) {
        this.used -= count;
    }

    float[] store(int node) {
        float[] a = this.shared[node];
        return a != null ? a : (this.shared[node] = new float[this.capacity]);
    }
}
