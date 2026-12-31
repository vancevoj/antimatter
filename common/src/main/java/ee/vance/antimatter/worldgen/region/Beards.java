package ee.vance.antimatter.worldgen.region;

import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.densityfunction.DensityVolume;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;

import java.util.List;

/**
 * The ground shaped under and around buildings (Beardifier.sampleVolume): every piece and junction visits only the blocks
 * it reaches, instead of every block asking every piece. The parts of a block are added in the game's order; what is left
 * out is zero.
 */
public final class Beards {
    /** How far the kernel reaches: 12 blocks to one side, 11 to the other. */
    private static final int REACH = 11;

    private Beards() {
    }

    /** Adds to what is in {@code values}, in the order of the volume (heights first). */
    public static void add(float[] values, DensityVolume v, List<Beardifier.Rigid> pieces, List<JigsawJunction> junctions) {
        for (int i = 0, n = pieces.size(); i < n; i++) {
            Beardifier.Rigid piece = pieces.get(i);
            BoundingBox box = piece.box();
            TerrainAdjustment kind = piece.terrainAdjustment();
            int ground = box.minY() + piece.groundLevelDelta(), low, high;
            switch (kind) {
                case BURY, BEARD_THIN -> {
                    low = ground - 12;
                    high = ground + 12;
                }
                case BEARD_BOX -> {
                    low = ground - REACH;
                    high = Math.max(ground, box.maxY()) + REACH;
                }
                case ENCAPSULATE -> {
                    low = box.minY() - 12;
                    high = box.maxY() + 12;
                }
                default -> {
                    continue;
                }
            }
            int y0 = first(low, v.minBlockY(), v.stepBlockY()), y1 = last(high, v.minBlockY(), v.stepBlockY(), v.sizeY());
            int z0 = first(box.minZ() - 12, v.minBlockZ(), v.stepBlockZ()), z1 = last(box.maxZ() + 12, v.minBlockZ(), v.stepBlockZ(), v.sizeZ());
            for (int x = first(box.minX() - 12, v.minBlockX(), v.stepBlockX()), x1 = last(box.maxX() + 12, v.minBlockX(), v.stepBlockX(), v.sizeX()); x <= x1; x++) {
                int bx = v.blockX(x), dx = Math.max(0, Math.max(box.minX() - bx, bx - box.maxX()));
                for (int z = z0; z <= z1; z++) {
                    int bz = v.blockZ(z), dz = Math.max(0, Math.max(box.minZ() - bz, bz - box.maxZ())), at = v.indexUnchecked(x, 0, z);
                    for (int y = y0; y <= y1; y++) {
                        int by = v.blockY(y), up = by - ground;
                        values[at + y] += switch (kind) {
                            case BURY -> Beardifier.getBuryContribution(dx, up / 2.0F, dz);
                            case BEARD_THIN -> Beardifier.getBeardContribution(dx, up, dz, up) * 0.8F;
                            case BEARD_BOX -> Beardifier.getBeardContribution(dx, Math.max(0, Math.max(ground - by, by - box.maxY())), dz, up) * 0.8F;
                            default -> Beardifier.getBuryContribution(dx / 2.0F, Math.max(0, Math.max(box.minY() - by, by - box.maxY())) / 2.0F, dz / 2.0F) * 0.8F;
                        };
                    }
                }
            }
        }
        for (int i = 0, n = junctions.size(); i < n; i++) {
            JigsawJunction j = junctions.get(i);
            int sx = j.getSourceX(), sy = j.getSourceGroundY(), sz = j.getSourceZ();
            int y0 = first(sy - 12, v.minBlockY(), v.stepBlockY()), y1 = last(sy + REACH, v.minBlockY(), v.stepBlockY(), v.sizeY());
            int z0 = first(sz - 12, v.minBlockZ(), v.stepBlockZ()), z1 = last(sz + REACH, v.minBlockZ(), v.stepBlockZ(), v.sizeZ());
            for (int x = first(sx - 12, v.minBlockX(), v.stepBlockX()), x1 = last(sx + REACH, v.minBlockX(), v.stepBlockX(), v.sizeX()); x <= x1; x++) {
                int dx = v.blockX(x) - sx;
                for (int z = z0; z <= z1; z++) {
                    int dz = v.blockZ(z) - sz, at = v.indexUnchecked(x, 0, z);
                    for (int y = y0; y <= y1; y++) {
                        int dy = v.blockY(y) - sy;
                        values[at + y] += Beardifier.getBeardContribution(dx, dy, dz, dy) * 0.4F;
                    }
                }
            }
        }
    }

    /** The first index of an axis at or above a block, the last one at or below it. */
    private static int first(int block, int min, int step) {
        return Math.max(0, Math.ceilDiv(block - min, step));
    }

    private static int last(int block, int min, int step, int size) {
        return Math.min(size - 1, Math.floorDiv(block - min, step));
    }
}
