package ee.vance.antimatter.worldgen;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.NoiseBiomeResolver;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;

import java.util.Arrays;
import java.util.concurrent.atomic.LongAdder;

/**
 * The biomes of a new chunk for every block, from the biome of every 4 by 4 by 4 blocks.
 *
 * <p>Each corner of that grid is moved a little by three random numbers, and a block takes the biome of the nearest
 * corner. The game makes those numbers for all corners of the chunk and its margin; here they are made for the corners of
 * the cells in which two biomes meet, everywhere else nobody reads them. Same numbers, same sums in the same order, and
 * biomes enter a section's palette in the same order.
 */
public final class BiomeBorders {
    public static final LongAdder CELLS = new LongAdder();
    private static final double[][] PARTS = {{0.0, 0.25, 0.5, 0.75}, {-1.0, -0.75, -0.5, -0.25}};
    /** A chunk with its margin of one quart on every side. */
    private static final int SIDE = 6;

    private final int minX;
    private final int minY;
    private final int minZ;
    private final int sizeY;
    private final long seed;
    /** The number of the biome at each corner (x, z, y), the biomes by number, and which of them a layer holds. */
    private final byte[] at;
    @SuppressWarnings("unchecked")
    private Holder<Biome>[] biomes = new Holder[8];
    private int count;
    private final long[] layers;
    /** The three offsets of each corner, once somebody needs them. */
    private double[] offsets;
    private boolean[] made;
    // one mixed cell: for each corner the square of its distance along one axis for the four places in the cell
    private double[] squares;
    private int[] blocks;
    private final int[] corner = new int[8];
    private final int[] number = new int[64];

    private BiomeBorders(int minX, int minY, int minZ, int sizeY, long seed) {
        this.minX = minX;
        this.minY = minY;
        this.minZ = minZ;
        this.sizeY = sizeY;
        this.seed = seed;
        this.at = new byte[SIDE * SIDE * sizeY];
        this.layers = new long[sizeY];
    }

    /** Null when a chunk has more biomes than this is made for. */
    public static BiomeBorders of(NoiseBiomeResolver resolver, int minX, int minY, int minZ, int sizeY, long seed) {
        if (!BiomeColumns.active()) {
            return null;
        }
        BiomeBorders b = new BiomeBorders(minX, minY, minZ, sizeY, seed);
        return b.read(resolver) ? b : null;
    }

    private boolean read(NoiseBiomeResolver resolver) {
        Holder<Biome> last = null;
        int number = -1, i = 0;
        for (int x = 0; x < SIDE; x++) {
            for (int z = 0; z < SIDE; z++) {
                for (int y = 0; y < this.sizeY; y++) {
                    Holder<Biome> biome = resolver.getNoiseBiome(this.minX + x, this.minY + y, this.minZ + z);
                    if (biome != last) {
                        number = this.number(biome);
                        if (number < 0) {
                            return false;
                        }
                        last = biome;
                    }
                    this.at[i++] = (byte) number;
                    this.layers[y] |= 1L << number;
                }
            }
        }
        return true;
    }

    private int number(Holder<Biome> biome) {
        for (int i = 0; i < this.count; i++) {
            if (biome.equals(this.biomes[i])) {
                return i;
            }
        }
        if (this.count == 64) {
            return -1;
        }
        if (this.count == this.biomes.length) {
            this.biomes = Arrays.copyOf(this.biomes, this.count * 2);
        }
        this.biomes[this.count] = biome;
        return this.count++;
    }

    private int index(int x, int y, int z) {
        return (x * SIDE + z) * this.sizeY + y;
    }

    /** What the game makes of a section. */
    public PalettedContainer<Holder<Biome>> section(PalettedContainerRO<Holder<Biome>> old, int minBlockY) {
        int bottom = (minBlockY >> 2) - this.minY;
        long found = 0;
        for (int y = bottom - 1; y < bottom + 5; y++) {
            found |= this.layers[y];
        }
        int many = Long.bitCount(found);
        PalettedContainer<Holder<Biome>> made = old.recreate(this.biomes[this.at[this.index(1, bottom, 1)]], Mth.ceillog2(many));
        if (many > 1) {
            this.fill(made, bottom - 1);
        }
        return made;
    }

    private void fill(PalettedContainer<Holder<Biome>> made, int below) {
        PalettedContainer.Data<Holder<Biome>> data = made.data;
        int[] number = this.number;
        Arrays.fill(number, 0, this.count, -1);
        int[] blocks = this.blocks;
        if (blocks == null) {
            this.blocks = blocks = new int[4096];
        }
        byte[] at = this.at;
        int sz = this.sizeY, sx = SIDE * this.sizeY;
        for (int x = 0; x < 5; x++) {
            int x0 = Math.max(x * 4 - 2, 0), x1 = Math.min(x * 4 + 2, 16);
            for (int z = 0; z < 5; z++) {
                int z0 = Math.max(z * 4 - 2, 0), z1 = Math.min(z * 4 + 2, 16);
                int i = this.index(x, below, z);
                for (int y = 0; y < 5; y++, i++) {
                    int y0 = Math.max(y * 4 - 2, 0), y1 = Math.min(y * 4 + 2, 16);
                    int b = at[i];
                    if (at[i + sz] == b && at[i + 1] == b && at[i + sz + 1] == b && at[i + sx] == b && at[i + sx + sz] == b && at[i + sx + 1] == b && at[i + sx + sz + 1] == b) {
                        int id = this.id(b, data, made);
                        for (int by = y0; by < y1; by++) {
                            for (int bz = z0; bz < z1; bz++) {
                                int o = by << 8 | bz << 4;
                                for (int bx = x0; bx < x1; bx++) {
                                    blocks[o + bx] = id;
                                }
                            }
                        }
                    } else {
                        this.mixed(data, made, blocks, i, sx, sz, x0, x1, y0, y1, z0, z1);
                    }
                }
            }
        }
        if (made.data != data) {
            throw new IllegalStateException("a section's palette grew although its size was known");
        }
        int bits = data.storage().getBits(), per = 64 / bits, next = 0;
        long[] raw = data.storage().getRaw();
        for (int l = 0; l < raw.length; l++) {
            long v = 0;
            for (int s = 0, end = Math.min(per, 4096 - next); s < end; s++) {
                v |= (long) blocks[next++] << s * bits;
            }
            raw[l] = v;
        }
    }

    /** The palette number of a biome; the first question puts it into the palette, as in the game. */
    private int id(int biome, PalettedContainer.Data<Holder<Biome>> data, PalettedContainer<Holder<Biome>> made) {
        int id = this.number[biome];
        return id >= 0 ? id : (this.number[biome] = data.palette().idFor(this.biomes[biome], made));
    }

    private void corners(int i, int sx, int sz) {
        if (this.offsets == null) {
            this.offsets = new double[this.at.length * 3];
            this.made = new boolean[this.at.length];
            this.squares = new double[8 * 12];
        }
        for (int k = 0; k < 8; k++) {
            int c = i + ((k & 4) == 0 ? 0 : sx) + ((k & 2) == 0 ? 0 : 1) + ((k & 1) == 0 ? 0 : sz);
            this.corner[k] = c;
            int o = c * 3;
            if (!this.made[c]) {
                this.made[c] = true;
                int y = c % this.sizeY, column = c / this.sizeY;
                long s = BiomeManager.prepareFiddleSeed(this.seed, this.minX + column / SIDE, this.minY + y, this.minZ + column % SIDE);
                this.offsets[o] = BiomeManager.getFiddle(s);
                s = BiomeManager.nextFiddleSeed(this.seed, s);
                this.offsets[o + 1] = BiomeManager.getFiddle(s);
                s = BiomeManager.nextFiddleSeed(this.seed, s);
                this.offsets[o + 2] = BiomeManager.getFiddle(s);
            }
            for (int a = 0; a < 3; a++) {
                double[] parts = PARTS[k >> 2 - a & 1];
                for (int p = 0; p < 4; p++) {
                    this.squares[(k * 3 + a) * 4 + p] = Mth.square(parts[p] + this.offsets[o + a]);
                }
            }
        }
    }

    private void mixed(PalettedContainer.Data<Holder<Biome>> data, PalettedContainer<Holder<Biome>> made, int[] blocks, int i, int sx, int sz, int x0, int x1, int y0, int y1, int z0, int z1) {
        CELLS.increment();
        this.corners(i, sx, sz);
        double[] squares = this.squares;
        // the game goes x, z, y through the cell and adds x + y + z
        for (int x = x0; x < x1; x++) {
            int px = x + 2 & 3;
            for (int z = z0; z < z1; z++) {
                int pz = z + 2 & 3;
                for (int y = y0; y < y1; y++) {
                    int py = y + 2 & 3, best = 0;
                    double min = Double.POSITIVE_INFINITY;
                    for (int k = 0, o = 0; k < 8; k++, o += 12) {
                        double d = squares[o + px] + squares[o + 4 + py] + squares[o + 8 + pz];
                        if (min > d) {
                            min = d;
                            best = k;
                        }
                    }
                    blocks[y << 8 | z << 4 | x] = this.id(this.at[this.corner[best]], data, made);
                }
            }
        }
    }

    /** The biome of one block of the chunk. */
    public Holder<Biome> biome(int x, int y, int z) {
        int i = this.index((x - 2 >> 2) - this.minX, (y - 2 >> 2) - this.minY, (z - 2 >> 2) - this.minZ);
        this.corners(i, SIDE * this.sizeY, this.sizeY);
        int px = x - 2 & 3, py = y - 2 & 3, pz = z - 2 & 3, best = 0;
        double min = Double.POSITIVE_INFINITY;
        for (int k = 0, o = 0; k < 8; k++, o += 12) {
            double d = this.squares[o + px] + this.squares[o + 4 + py] + this.squares[o + 8 + pz];
            if (min > d) {
                min = d;
                best = k;
            }
        }
        return this.biomes[this.at[this.corner[best]]];
    }

    static String line() {
        return CELLS.sum() + " cells with a border";
    }

    /** Something went wrong: the game's own way from now on. */
    public static void fail(Throwable t) {
        Guard.fail(Feature.WORLDGEN_BIOMES, t);
    }
}
