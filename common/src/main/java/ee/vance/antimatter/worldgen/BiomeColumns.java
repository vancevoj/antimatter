package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.levelgen.densityfunction.DensityBuffer;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;

import java.util.Set;
import java.util.concurrent.atomic.LongAdder;

/**
 * The biomes of a new chunk with a few searches per column.
 *
 * <p>In a column only the depth of the points differs. The leaves of one depth range all get the same extra distance from
 * it, so the nearest of them is the same at every height ({@link ClimateTree.Layer}); what is left per point is to
 * compare the winners of the few depth ranges. Of equally near leaves the first in the game's order wins, in a search and
 * between the ranges.
 *
 * <p>The game keeps its last leaf per thread and only leaves it for a nearer one, so on a tie the last leaf wins. That
 * is asked for every point here as well, and the last leaf is handed on as the game does.
 *
 * <p>One thread at a time, like the game's own resolver of a chunk.
 */
public final class BiomeColumns implements NoiseBiomeResolver {
    public static final LongAdder POINTS = new LongAdder();
    public static final LongAdder SEARCHES = new LongAdder();
    private static volatile boolean checked;

    private final Climate.RTree<Holder<Biome>> tree;
    private final ClimateTree flat;
    private final ClimateTree.Layer[] layers;
    private final int minX;
    private final int minY;
    private final int minZ;
    private final int sizeY;
    private final int sizeZ;
    private final float[][] points;
    /** Per column: 0 not looked at, 1 only the depth differs from bottom to top, -1 more differs. */
    private final byte[] kind;
    /** Per column: the numbers of the five other axes, and for each layer its winner and the winner's distance without the depth. */
    private final long[] fixed;
    private final int[] winner;
    private final long[] distance;
    private final long[] best = new long[1];
    /** The last leaf asked for its number. */
    private Climate.RTree.Leaf<Holder<Biome>> known;
    private int number = -1;

    public BiomeColumns(Climate.RTree<Holder<Biome>> tree, ClimateTree flat, DensityVolume volume, int minX, int minY, int minZ,
                        DensityBuffer temperature, DensityBuffer vegetation, DensityBuffer continents, DensityBuffer erosion, DensityBuffer depth, DensityBuffer ridges) {
        this.tree = tree;
        this.flat = flat;
        this.layers = flat.layers;
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.sizeY = volume.sizeY();
        this.sizeZ = volume.sizeZ();
        int columns = volume.sizeX() * this.sizeZ, layers = this.layers == null ? 0 : this.layers.length;
        this.points = new float[][] {temperature.values, vegetation.values, continents.values, erosion.values, depth.values, ridges.values};
        this.kind = new byte[columns];
        this.fixed = new long[columns * 6];
        this.winner = new int[columns * layers];
        this.distance = new long[columns * layers];
        POINTS.add((long) columns * this.sizeY);
    }

    /** Looks at a column for the first time. */
    private boolean column(int c) {
        int f = c * 6, from = c * this.sizeY, to = from + this.sizeY;
        boolean same = this.layers != null;
        for (int a = 0; a < 6 && same; a++) {
            if (a != 4) {
                float[] p = this.points[a];
                float v = p[from];
                this.fixed[f + a] = Climate.quantizeCoord(v);
                same = ClimateTree.usual(this.fixed[f + a]);
                for (int i = from + 1; same && i < to; i++) {
                    same = p[i] == v;
                }
            }
        }
        this.kind[c] = (byte) (same ? 1 : -1);
        if (!same) {
            return false;
        }
        int many = this.layers.length;
        for (int k = 0; k < many; k++) {
            ClimateTree.Layer layer = this.layers[k];
            this.best[0] = Long.MAX_VALUE;
            if (c > 0 && this.kind[c - 1] == 1) {   // the winner next door bounds the search
                this.best[0] = layer.tree.distance(this.winner[(c - 1) * many + k], this.fixed[f], this.fixed[f + 1], this.fixed[f + 2], this.fixed[f + 3], 0, this.fixed[f + 5]) + 1;
            }
            this.winner[c * many + k] = layer.tree.first(this.fixed[f], this.fixed[f + 1], this.fixed[f + 2], this.fixed[f + 3], 0, this.fixed[f + 5], this.best);
            this.distance[c * many + k] = this.best[0];
        }
        SEARCHES.add(many);
        return true;
    }

    @Override
    @SuppressWarnings("unchecked")
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ) {
        int c = (quartX - this.minX) * this.sizeZ + quartZ - this.minZ;
        int index = c * this.sizeY + quartY - this.minY;
        ClimateTree t = this.flat;
        Climate.RTree.Leaf<Holder<Biome>> last = this.tree.lastResult.get();
        long depth = Climate.quantizeCoord(this.points[4][index]);
        if (!ClimateTree.usual(depth)) {
            return this.game(index, depth);
        }
        Climate.RTree.Leaf<Holder<Biome>> leaf;
        if (this.kind[c] > 0 || this.kind[c] == 0 && this.column(c)) {
            long near = Long.MAX_VALUE;
            int number = -1;
            ClimateTree.Layer[] layers = this.layers;
            for (int k = 0, o = c * layers.length; k < layers.length; k++, o++) {
                ClimateTree.Layer layer = layers[k];
                long d = ClimateTree.side(depth, layer.high, layer.low);
                d = d * d + this.distance[o];
                if (d <= near) {
                    int n = layer.leaf[this.winner[o]];
                    if (d < near || n < number) {
                        near = d;
                        number = n;
                    }
                }
            }
            leaf = (Climate.RTree.Leaf<Holder<Biome>>) t.leaves[number];
            if (leaf == last) {
                return last.value;
            }
            int before = this.number(last), f = c * 6;
            if (before >= 0 && t.distance(before, this.fixed[f], this.fixed[f + 1], this.fixed[f + 2], this.fixed[f + 3], depth, this.fixed[f + 5]) == near) {
                return last.value;
            }
        } else {
            long t0 = Climate.quantizeCoord(this.points[0][index]), t1 = Climate.quantizeCoord(this.points[1][index]), t2 = Climate.quantizeCoord(this.points[2][index]);
            long t3 = Climate.quantizeCoord(this.points[3][index]), t5 = Climate.quantizeCoord(this.points[5][index]);
            if (!(ClimateTree.usual(t0) && ClimateTree.usual(t1) && ClimateTree.usual(t2) && ClimateTree.usual(t3) && ClimateTree.usual(t5))) {
                return this.game(index, depth);
            }
            int before = this.number(last);
            this.best[0] = before < 0 ? Long.MAX_VALUE : t.distance(before, t0, t1, t2, t3, depth, t5);
            SEARCHES.increment();
            int number = t.first(t0, t1, t2, t3, depth, t5, this.best);
            if (number < 0) {   // nothing nearer than the last leaf
                return last.value;
            }
            leaf = (Climate.RTree.Leaf<Holder<Biome>>) t.leaves[number];
        }
        this.tree.lastResult.set(leaf);
        return leaf.value;
    }

    private int number(Climate.RTree.Leaf<Holder<Biome>> leaf) {
        if (leaf != this.known) {
            this.known = leaf;
            this.number = this.flat.number(leaf);
        }
        return this.number;
    }

    /** The game's own search. */
    private Holder<Biome> game(int index, long depth) {
        return this.tree.search(new Climate.TargetPoint(Climate.quantizeCoord(this.points[0][index]), Climate.quantizeCoord(this.points[1][index]), Climate.quantizeCoord(this.points[2][index]),
                Climate.quantizeCoord(this.points[3][index]), depth, Climate.quantizeCoord(this.points[5][index])), Climate.RTree.Node::distance);
    }

    /** The flat numbers of a tree, made once; null when it cannot be done for this one. */
    public static ClimateTree flat(Climate.RTree<?> tree) {
        Object f = tree.antimatter$flat;
        if (f == null) {
            f = ClimateTree.of(tree);
            tree.antimatter$flat = f == null ? tree : f;   // the tree itself: tried, not possible
        }
        return f instanceof ClimateTree c ? c : null;
    }

    public static boolean active() {
        if (!Feature.WORLDGEN_BIOMES.on()) {
            return false;
        }
        if (!checked) {
            check();
        }
        return Feature.WORLDGEN_BIOMES.on();
    }

    private static synchronized void check() {
        if (checked) {
            return;
        }
        try {
            String other = ForeignMixins.touching("net.minecraft.world.level.biome.MultiNoiseBiomeSource", Set.of("createResolverForChunk", "getNoiseBiome"));
            for (String c : new String[] {"Climate", "Climate$ParameterList", "Climate$RTree", "Climate$RTree$Node", "Climate$RTree$Leaf", "Climate$RTree$SubTree", "Climate$Parameter"}) {
                other = other != null ? other : ForeignMixins.touching("net.minecraft.world.level.biome." + c, Set.of("findValue", "findValueIndex", "search", "distance", "quantizeCoord", "target"));
            }
            other = other != null ? other : ForeignMixins.touching("net.minecraft.world.level.biome.CachedChunkBiomeResolver", Set.of());
            if (other != null) {
                Guard.disable(Feature.WORLDGEN_BIOMES, "another mod changes how biomes are searched (" + other + ")");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.WORLDGEN_BIOMES, t);
        }
        checked = true;
    }

    public static String line() {
        String state = Feature.WORLDGEN_BIOMES.on() ? "on" : (Guard.blocked(Feature.WORLDGEN_BIOMES) ? "stepped aside" : "off");
        return "biomes: " + state + ", " + POINTS.sum() + " points with " + SEARCHES.sum() + " searches, " + BiomeBorders.line();
    }
}
