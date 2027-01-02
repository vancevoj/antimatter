package rip.antimatter.modern;

import it.unimi.dsi.fastutil.objects.Reference2DoubleArrayMap;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributeMap;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import net.minecraft.world.level.chunk.SingleValuePalette;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;

/**
 * Sky, fog and music come from the biomes around the camera: 216 of them, looked up one by one in every tick. Here the
 * sections they lie in are looked at first. The camera has not moved and no section is new: the weights of the last tick
 * hold. All of them hold one and the same biome: that one is the answer. Otherwise the same 216 places are weighed in
 * the same order, without asking the level for the chunk each time.
 */
public final class BiomeSamples {
    private static final double[] KERNEL = {0.0, 1.0, 4.0, 6.0, 4.0, 1.0, 0.0};

    /** What an interpolator remembers of its last sampling. */
    public static final class Memory {
        private Vec3 position;
        private final Object[] seen = new Object[27], now = new Object[27];
        private EnvironmentAttributeMap[] sources = new EnvironmentAttributeMap[8];
        private double[] sums = new double[8];
        private final double[] wx = new double[6], wy = new double[6], wz = new double[6];

        /** The world is left: nothing of it is kept. */
        public void forget() {
            position = null;
            Arrays.fill(seen, null);
            Arrays.fill(now, null);
        }
    }

    private BiomeSamples() {
    }

    /** True: {@code weights} holds what the game would have put there. */
    @SuppressWarnings("unchecked")
    public static boolean sample(Level level, Vec3 at, Memory m, Reference2DoubleArrayMap<EnvironmentAttributeMap> weights) {
        double px = at.x * 0.25 - 0.5, py = at.y * 0.25 - 0.5, pz = at.z * 0.25 - 0.5;
        int qx = Mth.floor(px) - 2, qy = Mth.floor(py) - 2, qz = Mth.floor(pz) - 2;
        int minY = level.getMinY(), maxY = level.getMaxY();
        int sx = qx * 4 + 2 >> 4, sz = qz * 4 + 2 >> 4, sy = Math.clamp(qy * 4 + 2, minY, maxY) >> 4;
        int nx = (qx * 4 + 22 >> 4) - sx + 1, nz = (qz * 4 + 22 >> 4) - sz + 1, ny = (Math.clamp(qy * 4 + 22, minY, maxY) >> 4) - sy + 1;
        Object[] now = m.now;
        Arrays.fill(now, null);
        Holder<Biome> only = null;
        boolean one = true, same = at.equals(m.position) && !weights.isEmpty();
        for (int x = 0; x < nx; x++) {
            for (int z = 0; z < nz; z++) {
                ChunkAccess chunk = level.getChunkSource().getChunk(sx + x, sz + z, net.minecraft.world.level.chunk.status.ChunkStatus.BIOMES, false);
                if (chunk == null || chunk.getClass() != LevelChunk.class) return false;
                LevelChunkSection[] sections = chunk.getSections();
                int first = chunk.getSectionIndexFromSectionY(sy);
                for (int y = 0; y < ny; y++) {
                    PalettedContainerRO<Holder<Biome>> biomes = sections[first + y].getBiomes();
                    int i = x * 9 + z * 3 + y;
                    now[i] = biomes;
                    if (m.seen[i] != biomes) same = false;
                    if (one) {
                        if (biomes instanceof PalettedContainer<Holder<Biome>> c && c.data.palette() instanceof SingleValuePalette<Holder<Biome>> p) {
                            Holder<Biome> b = p.valueFor(0);
                            if (only == null) only = b;
                            else if (only != b) one = false;
                        } else one = false;
                    }
                }
            }
        }
        if (same) {
            return true;
        }
        m.position = at;
        System.arraycopy(now, 0, m.seen, 0, 27);
        weights.clear();
        if (one) {
            weights.put(only.value().getAttributes(), 4096.0); // the only source: how much it weighs does not matter
            return true;
        }
        double rx = px - (qx + 2), ry = py - (qy + 2), rz = pz - (qz + 2);
        for (int i = 0; i < 6; i++) {
            m.wx[i] = Mth.lerp(rx, KERNEL[i + 1], KERNEL[i]);
            m.wy[i] = Mth.lerp(ry, KERNEL[i + 1], KERNEL[i]);
            m.wz[i] = Mth.lerp(rz, KERNEL[i + 1], KERNEL[i]);
        }
        int count = 0;
        for (int z = 0; z < 6; z++) {
            int bz = (qz + z) * 4 + 2;
            for (int x = 0; x < 6; x++) {
                int bx = (qx + x) * 4 + 2;
                double weightX = m.wx[x];
                for (int y = 0; y < 6; y++) {
                    int by = Math.clamp((qy + y) * 4 + 2, minY, maxY);
                    double weight = weightX * m.wy[y] * m.wz[z];
                    var biomes = (PalettedContainerRO<Holder<Biome>>) now[((bx >> 4) - sx) * 9 + ((bz >> 4) - sz) * 3 + (by >> 4) - sy];
                    EnvironmentAttributeMap source = biomes.get((bx >> 2) & 3, (by >> 2) & 3, (bz >> 2) & 3).value().getAttributes();
                    int k = 0;
                    while (k < count && m.sources[k] != source) k++;
                    if (k == count) {
                        if (k == m.sources.length) {
                            m.sources = Arrays.copyOf(m.sources, k * 2);
                            m.sums = Arrays.copyOf(m.sums, k * 2);
                        }
                        m.sources[k] = source;
                        m.sums[k] = weight;
                        count++;
                    } else m.sums[k] += weight;
                }
            }
        }
        for (int k = 0; k < count; k++) weights.put(m.sources[k], m.sums[k]);
        Arrays.fill(m.sources, 0, count, null);
        return true;
    }
}
