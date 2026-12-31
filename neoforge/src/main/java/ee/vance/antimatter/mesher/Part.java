package ee.vance.antimatter.mesher;

import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.Direction;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.List;

/**
 * One baked model part as plain numbers. Everything the game works out for a quad again and again (its box, whether it
 * is a whole face, the weights of its corners, its number among equal quads) is worked out once here, the game's way.
 */
final class Part {
    static final Direction[] DIRS = Direction.values();
    /** Bits of {@link #meta}. */
    static final int SHADE = 3, LAYER = 6, SIDE = 8, PARTIAL = 1 << 12, INNER = 1 << 15, CUBIC = 13, TINT = 16, GLOW = 24;

    /** Quads of side d (0 to 5, 6: never hidden) are from[d] to from[d + 1]. */
    final int[] from = new int[8];
    final int[] meta;
    /** Number among the quads that count as equal for the game, and where its record is. */
    final int[] id;
    final long[] record;
    /** 16 weights of each partial quad (four corners, four neighbors each). */
    final float[][] weights;
    /** Quads that are no whole side of their block, for the light of NeoForge. */
    final BakedQuad[] quads;
    boolean slanted, odd;
    /** How bright each quad is without smooth light, by the shading of the world it was asked for. */
    Flat flat;

    record Flat(net.minecraft.world.level.CardinalLighting of, int[] bright) {
    }
    /** The game looks at the first part only for this. */
    final boolean smooth;
    final boolean empty, hidesAll;

    private Part(int n, boolean smooth, boolean hidesAll) {
        meta = new int[n];
        id = new int[n];
        record = new long[n];
        weights = new float[n][];
        quads = new BakedQuad[n];
        this.smooth = smooth;
        this.hidesAll = hidesAll;
        empty = n == 0;
    }

    /** Null: something here does not fit the numbers (more than 255 tints): the game builds blocks with it. */
    static Part of(Table t, BlockStateModelPart part, boolean solid) {
        List<List<BakedQuad>> sides = new ArrayList<>(7);
        for (int d = 0; d < 7; d++) sides.add(part.getQuads(d < 6 ? DIRS[d] : null));
        return of(t, sides, part.useAmbientOcclusion(), solid);
    }

    /** @param sides the quads of the six sides and those that are never hidden */
    static Part of(Table t, List<List<BakedQuad>> sides, boolean smooth, boolean solid) {
        int n = 0;
        for (List<BakedQuad> l : sides) n += l.size();
        Part p = new Part(n, smooth, sides.get(6).isEmpty());
        int k = 0;
        for (int d = 0; d < 7; d++) {
            p.from[d] = k;
            for (BakedQuad q : sides.get(d)) {
                var m = q.materialInfo();
                if (m.tintIndex() < -1 || m.tintIndex() > 254 || m.lightEmission() < 0 || m.lightEmission() > 15) return null;
                int id = t.quad(q);
                long at = t.record(id);
                float[] w = new float[16];
                int bits = shape(q, w);
                Direction shade = m.shadeDirectionOverride() != null ? m.shadeDirectionOverride() : q.direction();
                p.meta[k] = q.direction().ordinal() | shade.ordinal() << SHADE | (solid ? 0 : m.layer().ordinal()) << LAYER | Records.side(at) << SIDE | bits
                        | m.tintIndex() + 1 << TINT | m.lightEmission() << GLOW;
                p.weights[k] = (bits & PARTIAL) != 0 ? w : null;
                p.quads[k] = q;
                p.slanted |= (bits & INNER) != 0;
                p.odd |= odd(q);
                p.id[k] = id;
                p.record[k++] = at;
            }
        }
        p.from[7] = k;
        return p;
    }

    /** Its direction is not the side it really faces: NeoForge lights it by the real one. */
    private static boolean odd(BakedQuad q) {
        org.joml.Vector3f a = new org.joml.Vector3f(q.position(2)).sub(q.position(0)), b = new org.joml.Vector3f(q.position(3)).sub(q.position(1));
        a.cross(b);
        return !(a.lengthSquared() > 1.0E-12F) || Direction.getApproximateNearest(a.x, a.y, a.z) != q.direction();
    }

    /** BlockModelLighter.prepareQuadShape, and the products its smooth lighting makes of the result. */
    private static int shape(BakedQuad q, float[] weights) {
        float minX = 32, minY = 32, minZ = 32, maxX = -32, maxY = -32, maxZ = -32;
        for (int i = 0; i < 4; i++) {
            Vector3fc v = q.position(i);
            minX = Math.min(minX, v.x());
            minY = Math.min(minY, v.y());
            minZ = Math.min(minZ, v.z());
            maxX = Math.max(maxX, v.x());
            maxY = Math.max(maxY, v.y());
            maxZ = Math.max(maxZ, v.z());
        }
        float[] s = {minY, maxY, minZ, maxZ, minX, maxX, 1.0F - minY, 1.0F - maxY, 1.0F - minZ, 1.0F - maxZ, 1.0F - minX, 1.0F - maxX};
        var info = BlockModelLighter.AdjacencyInfo.fromFacing(q.direction());
        for (int k = 0; k < 4; k++) {
            weights[k] = s[info.vert0Weights[2 * k].index] * s[info.vert0Weights[2 * k + 1].index];
            weights[4 + k] = s[info.vert1Weights[2 * k].index] * s[info.vert1Weights[2 * k + 1].index];
            weights[8 + k] = s[info.vert2Weights[2 * k].index] * s[info.vert2Weights[2 * k + 1].index];
            weights[12 + k] = s[info.vert3Weights[2 * k].index] * s[info.vert3Weights[2 * k + 1].index];
        }
        boolean partial = switch (q.direction()) {
            case DOWN, UP -> minX >= 1.0E-4F || minZ >= 1.0E-4F || maxX <= 0.9999F || maxZ <= 0.9999F;
            case NORTH, SOUTH -> minX >= 1.0E-4F || minY >= 1.0E-4F || maxX <= 0.9999F || maxY <= 0.9999F;
            case WEST, EAST -> minY >= 1.0E-4F || minZ >= 1.0E-4F || maxY <= 0.9999F || maxZ <= 0.9999F;
        };
        boolean flat = switch (q.direction()) {
            case DOWN, UP -> minY == maxY;
            case NORTH, SOUTH -> minZ == maxZ;
            case WEST, EAST -> minX == maxX;
        };
        boolean edge = switch (q.direction()) {
            case DOWN -> minY < 1.0E-4F;
            case UP -> maxY > 0.9999F;
            case NORTH -> minZ < 1.0E-4F;
            case SOUTH -> maxZ > 0.9999F;
            case WEST -> minX < 1.0E-4F;
            case EAST -> maxX > 0.9999F;
        };
        // 0: lit from its own block, 1: from the one in front, 2: from the one in front when the block collides as a full cube
        return (partial || !flat || !edge ? INNER : 0) | (partial && info.doNonCubicWeight ? PARTIAL : 0) | (!flat ? 0 : edge ? 1 : 2) << CUBIC;
    }
}
