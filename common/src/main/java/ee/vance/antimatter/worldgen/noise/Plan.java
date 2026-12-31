package ee.vance.antimatter.worldgen.noise;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctionCompiler;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunctions;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.densityfunction.DfRewriteRule;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;
import net.minecraft.world.level.levelgen.densityfunction.generator.ConstantFunction;
import net.minecraft.world.level.levelgen.densityfunction.generator.NoiseFunction;
import net.minecraft.world.level.levelgen.densityfunction.generator.SimpleDensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.BinaryFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.BlendDensityFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.CacheFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.ClampFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.IntervalSelectFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.LerpFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.RangeChoiceFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.UnaryFunction;
import net.minecraft.world.level.levelgen.densityfunction.op.upscale.UpscaleFunction;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;

/**
 * The final density of a world (is there stone at this block?) as a tree of nodes, and one run of it for a chunk or a column.
 * The outcome is the game's number wherever somebody reads the number. Where only the side of zero is read (solid blocks, and everything above the
 * height from which on the aquifer does not look at the number), it is any number on that side.
 */
public final class Plan {
    private static final int LAYERS = 63;
    final int minY, height;
    int cellX, cellY, cellZ, nodes;
    private Node root;
    /** The functions without a height that the game always asks, in every chunk. */
    private final List<Node.Flat> flats = new ArrayList<>();
    private final List<Node.Shared> onBlocks = new ArrayList<>();
    /** The game's caches that this plan leaves empty although the game fills them. */
    public final BitSet hidden = new BitSet();
    /** Why the game's own way is used, or null. */
    public String refusal;
    private final ConcurrentLinkedQueue<Frame> frames = new ConcurrentLinkedQueue<>();
    /** Game ticks since the last run; working space that nobody used for ten seconds is given back. */
    private volatile int idle;

    /** The parts this plan does not know. */
    private static final class Unknown extends RuntimeException {
        Unknown(String what) {
            super(what, null, false, false);
        }
    }

    public Plan(RandomState state, DensityFunction function, int minY, int height) {
        this.minY = minY;
        this.height = height;
        try {
            state.getSampler(function);   // the game compiles it first: its caches have their numbers then
            Reader reader = new Reader(state);
            this.root = reader.read(function, false, false);
            if (this.cellX == 0) throw new Unknown("nothing is interpolated");
            reader.hide(function);
        } catch (Unknown e) {
            this.refusal = e.getMessage();
            this.root = null;
        }
    }

    void tick() {
        int t = this.idle + 1;
        this.idle = t;
        if (t % 200 == 0) this.frames.clear();
    }

    int maxCoarse() {
        return (16 / this.cellX + 1) * (16 / this.cellZ + 1) * (Math.min(LAYERS, this.height / this.cellY) + 1);
    }

    /** Whether a function is only the game's own arithmetic on the place (buildings and foreign parts are not). */
    static boolean pure(DensityFunction f) {
        boolean[] good = {true};
        Reader.walk(f, part -> {
            if (part == SimpleDensityFunction.BEARDIFIER || !part.getClass().getName().startsWith("net.minecraft.")) good[0] = false;
        });
        return good[0];
    }

    private final class Reader {
        private final RandomState state;
        private final DensityFunctionCompiler compiler;
        private final Map<DensityFunction, Node>[] known = new Map[] {new HashMap<>(), new HashMap<>()};
        private final Map<DensityFunction, Node.Flat>[] flat = new Map[] {new HashMap<>(), new HashMap<>()};
        private final BitSet seen = new BitSet();

        Reader(RandomState state) {
            this.state = state;
            this.compiler = state.densityFunctionCompiler;
        }

        private <T extends Node> T add(T node) {
            node.id = Plan.this.nodes++;
            return node;
        }

        private static DensityFunction plain(DensityFunction f) {
            while (f instanceof DensityFunctions.HolderHolder h) f = h.function().value();
            return f;
        }

        Node read(DensityFunction given, boolean coarse, boolean sometimes) {
            DensityFunction f = plain(given);
            if (!f.getClass().getName().startsWith("net.minecraft.")) throw new Unknown(f.getClass().getName());
            if (f instanceof ConstantFunction c) return this.add(new Node.Constant(c.value()));
            int axes = f.domainAxes(), at = coarse ? 1 : 0;
            if ((axes & DensityFunction.AXIS_Y) == 0) {
                Node.Flat n = this.flat[at].get(f);
                if (n == null || n.sometimes && !sometimes) {
                    this.onlyKnown(f);
                    this.flat[at].put(f, n = this.add(new Node.Flat(this.state.getSampler(f), !coarse, sometimes)));
                    if (!sometimes) {
                        Plan.this.flats.add(n);
                        this.caches(f, this.seen);
                    }
                }
                return n;
            }
            if (axes == DensityFunction.AXIS_Y) {
                Node n = this.known[at].get(f);
                if (n == null) {
                    this.onlyKnown(f);
                    n = this.add(new Node.Height(this.state.getSampler(f), Plan.this.minY, Plan.this.height));
                    this.known[at].put(f, n);
                }
                return n;
            }
            if (axes != DensityFunction.ALL_AXES) throw new Unknown("a function along two axes: " + f.getDebugName());
            return switch (f) {
                case CacheFunction c -> {
                    Node n = this.known[at].get(c.input());
                    if (n == null) {
                        Node.Shared s = this.add(new Node.Shared(this.read(c.input(), coarse, sometimes)));
                        if (!coarse) Plan.this.onBlocks.add(s);
                        this.known[at].put(c.input(), n = s);
                    }
                    yield n;
                }
                case BlendDensityFunction b -> this.read(b.input(), coarse, sometimes);   // chunks next to old land take the game's way
                case BinaryFunction b -> this.binary(b, coarse, sometimes);
                case UnaryFunction u -> this.add(new Ops.Unary(u.type(), this.read(u.input(), coarse, sometimes)));
                case ClampFunction c -> {
                    var range = c.input().range();   // the game leaves out what its own idea of the range makes unnecessary
                    Node in = this.read(c.input(), coarse, sometimes);
                    if (c.min() <= range.min() && c.max() >= range.max()) yield in;
                    if (c.max() >= range.max()) yield this.add(new Ops.WithConstant(BinaryFunction.Type.MAX, in, c.min(), false));
                    if (c.min() <= range.min()) yield this.add(new Ops.WithConstant(BinaryFunction.Type.MIN, in, c.max(), false));
                    yield this.add(new Ops.Clamp(in, c.min(), c.max()));
                }
                case LerpFunction l -> this.add(new Ops.Lerp(this.read(l.alpha(), coarse, sometimes), this.read(l.first(), coarse, sometimes), this.read(l.second(), coarse, sometimes)));
                case RangeChoiceFunction r -> {
                    Node in = this.read(r.input(), coarse, sometimes);
                    yield this.add(new Ops.Choice(in, new float[] {r.minInclusive(), r.maxExclusive()},
                        new Node[] {this.read(r.whenInRange(), coarse, true), this.read(r.whenOutOfRange(), coarse, true)}, new int[] {1, 0, 1}));
                }
                case IntervalSelectFunction s -> {
                    Node in = this.read(s.input(), coarse, sometimes);
                    int n = s.functions().size();
                    if (n > 30) throw new Unknown("a choice of " + n);
                    Node[] parts = new Node[n];
                    int[] places = new int[n];
                    for (int i = 0; i < n; i++) {
                        parts[i] = this.read(s.functions().get(i), coarse, true);
                        places[i] = i;
                    }
                    yield this.add(new Ops.Choice(in, s.thresholds().toFloatArray(), parts, places));
                }
                case UpscaleFunction u -> this.upscale(u, coarse, sometimes);
                case NoiseFunction n when zero(n.shiftX()) && zero(n.shiftY()) && zero(n.shiftZ()) -> {
                    Perlin.Layer[] layers = Perlin.layers(this.compiler.context.createNoiseSampler(n.noise()), n.xzScale(), n.yScale(), 1.0F);
                    if (layers == null) throw new Unknown("a noise that is not the game's");
                    yield this.add(new Node.Noise(layers));
                }
                case BlendedNoise b when coarse -> {
                    var set = b.createFbmSet(this.compiler.context.createRandom(BlendedNoise.NOISE_SEED));
                    double xz = b.xzMultiplier(), y = b.yMultiplier();
                    Perlin.Layer[] first = Perlin.layers(set.minLimitNoise(), xz, y, 1.0F), second = Perlin.layers(set.maxLimitNoise(), xz, y, 1.0F),
                        choice = Perlin.layers(set.mainNoise(), xz / b.xzFactor(), y / b.yFactor(), 1.0F);
                    if (first == null || second == null || choice == null) throw new Unknown("a blended noise that is not the game's");
                    yield this.add(new Node.Blended(first, second, choice));
                }
                case SimpleDensityFunction s when s == SimpleDensityFunction.BEARDIFIER && !coarse -> this.add(new Node.Beard());
                default -> {
                    if (!coarse) throw new Unknown(f.getDebugName() + " at every block");
                    this.onlyKnown(f);
                    yield this.add(new Node.Other(this.state.getSampler(f)));
                }
            };
        }

        private static boolean zero(DensityFunction f) {
            return plain(f).equals(DensityFunctions.zero());
        }

        private Node binary(BinaryFunction b, boolean coarse, boolean sometimes) {
            BinaryFunction.Type t = b.type();
            if (t == BinaryFunction.Type.MIN || t == BinaryFunction.Type.MAX) {   // the game drops a part that by its own idea of the ranges never counts
                var l = b.left().range();
                var r = b.right().range();
                boolean min = t == BinaryFunction.Type.MIN;
                if (min ? l.max() < r.min() : l.min() > r.max()) return this.read(b.left(), coarse, sometimes);
                if (min ? r.max() < l.min() : r.min() > l.max()) return this.read(b.right(), coarse, sometimes);
            }
            Node left = this.read(b.left(), coarse, sometimes), right = this.read(b.right(), coarse, sometimes);
            if (left instanceof Node.Constant c) return this.add(new Ops.WithConstant(t, right, c.value, t == BinaryFunction.Type.SUB || t == BinaryFunction.Type.DIV));
            if (right instanceof Node.Constant c && t != BinaryFunction.Type.DIV) return this.add(new Ops.WithConstant(t, left, c.value, false));
            return this.add(new Ops.Binary(t, left, right));
        }

        private Node upscale(UpscaleFunction u, boolean coarse, boolean sometimes) {
            if (coarse) throw new Unknown("an interpolation inside another");
            for (UpscaleFunction.Axis a : new UpscaleFunction.Axis[] {u.x(), u.y(), u.z()})
                if (a.mode() != UpscaleFunction.Mode.INTERPOLATE_LINEAR || 16 % a.cellSize() != 0) throw new Unknown("interpolation " + a.mode() + " over " + a.cellSize());
            Plan p = Plan.this;
            int x = u.x().cellSize(), y = u.y().cellSize(), z = u.z().cellSize();
            if (p.cellX == 0) {
                p.cellX = x;
                p.cellY = y;
                p.cellZ = z;
                if (p.minY % y != 0 || p.height % y != 0 || x * z < 4) throw new Unknown("the world's height does not fit the interpolation");
            } else if (p.cellX != x || p.cellY != y || p.cellZ != z) throw new Unknown("interpolations of different sizes");
            Node in = this.read(u.input(), true, sometimes);
            return this.add(new Node.Upscale(in instanceof Node.Shared s ? s : this.add(new Node.Shared(in)), x, y, z));
        }

        /** Every part of a function that goes to the game's own sampler must be the game's. */
        private void onlyKnown(DensityFunction f) {
            walk(f, part -> {
                if (!part.getClass().getName().startsWith("net.minecraft.")) throw new Unknown(part.getClass().getName());
            });
        }

        private void caches(DensityFunction f, BitSet into) {
            walk(f, part -> {
                if (!(part instanceof CacheFunction c)) return;
                var prepared = this.compiler.preparedCaches.get(c.input());
                if (prepared == null) throw new Unknown("a cache the game does not know");
                into.set(prepared.id());
            });
        }

        void hide(DensityFunction f) {
            this.caches(f, Plan.this.hidden);
            Plan.this.hidden.andNot(this.seen);
        }

        private static void walk(DensityFunction f, java.util.function.Consumer<DensityFunction> see) {
            DensityFunction p = plain(f);
            see.accept(p);
            p.rewriteChildren(new DfRewriteRule() {
                @Override
                public DensityFunction rewrite(DensityFunction child) {
                    walk(child, see);
                    return child;
                }
            });
        }
    }

    boolean covers(DensityVolume v) {
        return v.minBlockY() >= this.minY && v.minBlockY() + v.sizeY() <= this.minY + this.height;
    }

    /** Whether this plan can answer for such a volume: a chunk or one column, whole blocks, without old land to blend with. */
    public boolean fits(DensityVolume v, SamplerContext context) {
        if (this.root == null || v.stepBlockX() != 1 || v.stepBlockY() != 1 || v.stepBlockZ() != 1) return false;
        // a volume one block high (a chunk without blocks) is interpolated by another formula along z in the game, with another last bit
        if (v.sizeY() == 1) return false;
        boolean chunk = v.sizeX() == 16 && v.sizeZ() == 16 && (v.minBlockX() & 15) == 0 && (v.minBlockZ() & 15) == 0;
        if (!chunk && (v.sizeX() != 1 || v.sizeZ() != 1)) return false;
        if (!this.covers(v) || (v.minBlockY() - this.minY) % this.cellY != 0) return false;
        if (context.getField(Blender.CONTEXT_KEY) != null || context.getField(Blender.ALPHA_KEY) != null || context.getField(Blender.OFFSET_KEY) != null) return false;
        Beardifier b = context.getField(Beardifier.CONTEXT_KEY);
        return b == null || b.getClass() == Beardifier.class;
    }

    /** Fills a chunk or column with exactly the game's numbers. */
    public void fill(SamplerContext context, DensityVolume v, DensityBuffer buffer) {
        this.fill(context, v, buffer, Integer.MAX_VALUE, true);
    }

    /**
     * Fills a chunk or column. Above readUpTo only the side of zero counts, and above zero the number counts only with readSolid.
     * Returns the height from which on nothing can be solid.
     */
    public int fill(SamplerContext context, DensityVolume v, DensityBuffer buffer, int readUpTo, boolean readSolid) {
        if (this.idle != 0) this.idle = 0;
        Frame f = this.frames.poll();
        if (f == null) f = new Frame(this);
        try {
            return this.fill(f, context, v, buffer.asArrayUnsafe(), readUpTo, readSolid);
        } finally {
            f.forgetAll();
            this.frames.add(f);
        }
    }

    private int fill(Frame f, SamplerContext context, DensityVolume v, float[] out, int readUpTo, boolean readSolid) {
        f.context = context;
        f.beard = context.getField(Beardifier.CONTEXT_KEY);
        boolean chunk = v.sizeX() == 16;
        int cx = this.cellX, cy = this.cellY, cz = this.cellZ, x0 = Math.floorDiv(v.minBlockX(), cx) * cx, z0 = Math.floorDiv(v.minBlockZ(), cz) * cz;
        f.minX = v.minBlockX();
        f.minZ = v.minBlockZ();
        f.sizeX = v.sizeX();
        f.sizeZ = v.sizeZ();
        f.inX = f.minX - x0;
        f.inZ = f.minZ - z0;
        int nx = chunk ? 16 / cx + 1 : f.inX == 0 ? 1 : 2, nz = chunk ? 16 / cz + 1 : f.inZ == 0 ? 1 : 2, cells = (v.sizeY() + cy - 1) / cy, air = v.minBlockY();
        int across = chunk ? 16 / cx : 1, deep = chunk ? 16 / cz : 1;
        Grid coarse = f.coarse, layers = f.layersGrid, cellsGrid = f.cells, cell = f.cell;
        long every = Node.all(across * deep);
        cell.forget();
        cellsGrid.forget();
        for (int start = 0; start < cells; start += LAYERS) {
            int n = Math.min(LAYERS, cells - start), y0 = v.minBlockY() + start * cy;
            f.minY = y0;
            f.layers = n;
            coarse.forget();
            coarse.place(nx, nz, n + 1, x0, z0, y0, cx, cz, cy);
            layers.forget();
            layers.place(1, 1, 0, x0, z0, y0, cx, cz, cy);
            cell.place(chunk ? cx : 1, chunk ? cz : 1, cy, x0, z0, y0, 1, 1, 1);
            cellsGrid.place(cell.nx, cell.nz, cy, x0, z0, y0, 1, 1, 1);
            cellsGrid.deep = deep;
            if (start == 0) for (Node.Flat flat : this.flats) flat.values(f);
            long all = Node.all(n), sign = 0;
            for (int k = 0; k < n; k++) if (y0 + k * cy > readUpTo) sign |= 1L << k;
            // what can be known without any noise: where the sky begins
            layers.guess = true;
            this.root.bounds(layers, all, sign);
            int top = n;
            while (top > 0 && (sign >>> top - 1 & 1) != 0 && this.root.high(layers, top - 1) <= 0) top--;
            if (top > 0) {
                f.layers = top;
                coarse.place(nx, nz, top + 1, x0, z0, y0, cx, cz, cy);
                layers.guess = false;
                Arrays.fill(layers.bounded, 0);
                this.root.bounds(layers, Node.all(top), sign);
            }
            f.forgetPart();
            for (int k = 0; k < n; k++) {
                int y = (start + k) * cy, tall = Math.min(cy, v.sizeY() - y);   // the topmost layer may be cut off
                boolean read = (sign >>> k & 1) == 0;
                if (k >= top) continue;
                float low = this.root.low(layers, k), high = this.root.high(layers, k);
                if (!read && high <= 0) {
                    same(out, v, y, tall, -1.0F);
                    continue;
                }
                air = y0 + (k + 1) * cy;
                if (low > 0 && !readSolid || low == high) {
                    same(out, v, y, tall, low);
                    continue;
                }
                cell.layer = cellsGrid.layer = k;
                cell.minY = cellsGrid.minY = y0 + k * cy;
                for (Node.Shared s : this.onBlocks) cellsGrid.bounded[s.id] = 0;
                this.root.bounds(cellsGrid, every, read ? 0 : every);
                for (int x = 0; x < across; x++) for (int z = 0; z < deep; z++) {
                    int number = x * deep + z;
                    low = this.root.low(cellsGrid, number);
                    high = this.root.high(cellsGrid, number);
                    if (low > 0 && !readSolid || low == high) box(out, v, x * cell.nx, y, z * cell.nz, cell, tall, low);
                    else if (!read && high <= 0) box(out, v, x * cell.nx, y, z * cell.nz, cell, tall, -1.0F);
                    else {
                        cell.cellX = x;
                        cell.cellZ = z;
                        for (Node.Shared s : this.onBlocks) cell.done[s.id] = 0;
                        float[] t = cell.take();
                        this.root.eval(cell, 1L << number, t);
                        cell.back(1);
                        for (int bx = 0, o = 0; bx < cell.nx; bx++) for (int bz = 0; bz < cell.nz; bz++, o += cy)
                            System.arraycopy(t, o, out, ((x * cell.nx + bx) * f.sizeZ + z * cell.nz + bz) * v.sizeY() + y, tall);
                    }
                }
            }
            if (top < n) for (int c = 0, columns = f.sizeX * f.sizeZ, to = Math.min(v.sizeY(), (start + n) * cy); c < columns; c++) {
                int o = c * v.sizeY();
                Arrays.fill(out, o + (start + top) * cy, o + to, -1.0F);
            }
        }
        return air;
    }

    private static void same(float[] out, DensityVolume v, int y, int n, float value) {
        for (int c = 0, columns = v.sizeX() * v.sizeZ(); c < columns; c++) {
            int o = c * v.sizeY() + y;
            Arrays.fill(out, o, o + n, value);
        }
    }

    private static void box(float[] out, DensityVolume v, int x, int y, int z, Grid cell, int tall, float value) {
        for (int bx = 0; bx < cell.nx; bx++) for (int bz = 0; bz < cell.nz; bz++) {
            int o = ((x + bx) * v.sizeZ() + z + bz) * v.sizeY() + y;
            Arrays.fill(out, o, o + tall, value);
        }
    }

    public String describe() {
        return this.refusal != null ? "the game's own way: " + this.refusal
            : this.nodes + " parts, " + this.root.cost + " noise layers, cells of " + this.cellX + " x " + this.cellY + " x " + this.cellZ + ", " + this.hidden.cardinality() + " caches not filled";
    }
}
