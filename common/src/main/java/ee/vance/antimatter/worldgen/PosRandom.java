package ee.vance.antimatter.worldgen;

import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

/**
 * A reusable stand-in for the {@code XoroshiroRandomSource} that {@code XoroshiroPositionalRandomFactory.at(x, y, z)}
 * makes (three objects per call: the source, its Xoroshiro128++ state and its Gaussian helper). {@link #at} seeds it
 * the way that constructor does (position hash xor the factory's low seed, its high seed, the all-zero guard) and every
 * draw is vanilla's arithmetic, so the values are the same bit for bit (checked against vanilla by
 * {@code AllocFreeRandomCheck}). One instance per call site and thread: the site draws from it before it asks again.
 */
public final class PosRandom implements RandomSource {
    private long lo;
    private long hi;
    private double nextNextGaussian;
    private boolean haveNextNextGaussian;

    /** This source in the state of {@code new XoroshiroRandomSource(Mth.getSeed(x, y, z) ^ seedLo, seedHi)}. */
    public PosRandom at(long seedLo, long seedHi, int x, int y, int z) {
        set(Mth.getSeed(x, y, z) ^ seedLo, seedHi);
        return this;
    }

    private void set(long l, long h) {
        if ((l | h) == 0L) {
            l = RandomSupport.GOLDEN_RATIO_64;
            h = RandomSupport.SILVER_RATIO_64;
        }
        this.lo = l;
        this.hi = h;
        this.haveNextNextGaussian = false;
    }

    @Override
    public long nextLong() {
        long i = this.lo;
        long j = this.hi;
        long k = Long.rotateLeft(i + j, 17) + i;
        j ^= i;
        this.lo = Long.rotateLeft(i, 49) ^ j ^ j << 21;
        this.hi = Long.rotateLeft(j, 28);
        return k;
    }

    @Override
    public RandomSource fork() {
        return new XoroshiroRandomSource(this.nextLong(), this.nextLong());
    }

    @Override
    public PositionalRandomFactory forkPositional() {
        return new XoroshiroRandomSource.XoroshiroPositionalRandomFactory(this.nextLong(), this.nextLong());
    }

    @Override
    public void setSeed(long seed) {
        RandomSupport.Seed128bit s = RandomSupport.upgradeSeedTo128bit(seed);
        set(s.seedLo(), s.seedHi());
    }

    @Override
    public int nextInt() {
        return (int) this.nextLong();
    }

    @Override
    public int nextInt(int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("Bound must be positive");
        }
        long i = Integer.toUnsignedLong(this.nextInt());
        long j = i * (long) bound;
        long k = j & 4294967295L;
        if (k < (long) bound) {
            for (int l = Integer.remainderUnsigned(~bound + 1, bound); k < (long) l; k = j & 4294967295L) {
                i = Integer.toUnsignedLong(this.nextInt());
                j = i * (long) bound;
            }
        }
        return (int) (j >> 32);
    }

    @Override
    public boolean nextBoolean() {
        return (this.nextLong() & 1L) != 0L;
    }

    @Override
    public float nextFloat() {
        return (float) (this.nextLong() >>> 40) * 5.9604645E-8F;
    }

    @Override
    public double nextDouble() {
        return (double) (this.nextLong() >>> 11) * 1.110223E-16F;
    }

    @Override
    public double nextGaussian() {
        if (this.haveNextNextGaussian) {
            this.haveNextNextGaussian = false;
            return this.nextNextGaussian;
        }
        double d0;
        double d1;
        double d2;
        do {
            d0 = 2.0 * this.nextDouble() - 1.0;
            d1 = 2.0 * this.nextDouble() - 1.0;
            d2 = Mth.square(d0) + Mth.square(d1);
        } while (d2 >= 1.0 || d2 == 0.0);
        double d3 = Math.sqrt(-2.0 * Math.log(d2) / d2);
        this.nextNextGaussian = d1 * d3;
        this.haveNextNextGaussian = true;
        return d0 * d3;
    }

    @Override
    public void consumeCount(int count) {
        for (int i = 0; i < count; i++) {
            this.nextLong();
        }
    }
}
