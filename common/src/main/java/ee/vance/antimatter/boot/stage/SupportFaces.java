package ee.vance.antimatter.boot.stage;

import ee.vance.antimatter.sim.ForeignMixins;
import ee.vance.antimatter.core.Log;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.CubeVoxelShape;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** Completed support tests for immutable stock shapes, bounded to the first load. */
final class SupportFaces {
    private record Row(VoxelShape shape, boolean[] tests) {}
    private final AtomicReferenceArray<Row> rows;

    SupportFaces(int capacity) {
        if (capacity < 1 || Integer.bitCount(capacity) != 1) {
            throw new IllegalArgumentException("Expected a power of two");
        }
        rows = new AtomicReferenceArray<>(capacity);
    }

    private int slot(VoxelShape shape) {
        int hash = System.identityHashCode(shape);
        return (hash ^ (hash >>> 16)) & (rows.length() - 1);
    }

    void save(VoxelShape shape, boolean[] tests) {
        rows.set(slot(shape), new Row(shape, tests.clone()));
    }

    boolean copyRemaining(VoxelShape shape, boolean[] dest) {
        Row row = rows.get(slot(shape));
        if (row == null || row.shape != shape || row.tests.length != 18 || dest.length != 18
                || !Arrays.equals(row.tests, 0, 3, dest, 0, 3)) {
            return false;
        }
        System.arraycopy(row.tests, 3, dest, 3, 15);
        return true;
    }

    static boolean stock(VoxelShape shape) {
        return shape != null && (shape.getClass() == CubeVoxelShape.class || shape.getClass() == ArrayVoxelShape.class);
    }

    // Only skip work in the stock support loop. Keep callbacks on changed shapes or support rules.
    private static boolean unchanged(String owner) {
        if (owner == null) return true;
        Log.info("Keeping every block support test for " + owner);
        return false;
    }

    static boolean compatible() {
        SupportType[] types = SupportType.values();
        if (types.length != 3 || types[0] != SupportType.FULL || types[1] != SupportType.CENTER || types[2] != SupportType.RIGID) {
            return false;
        }
        for (SupportType type : types) {
            if (!unchanged(ForeignMixins.touching(type.getClass().getName(), Set.of()))) return false;
        }
        return unchanged(ForeignMixins.touchingCall("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase$Cache", "<init>", Set.of("isSupporting", "values", "getFaceSupportIndex")))
                && unchanged(ForeignMixins.touching("net.minecraft.world.level.block.state.BlockBehaviour$BlockStateBase", Set.of("getBlockSupportShape")))
                && unchanged(ForeignMixins.touching("net.minecraft.world.level.block.Block", Set.of("isFaceFull", "isShapeFullBlock")))
                && unchanged(ForeignMixins.touching(VoxelShape.class.getName(), Set.of("getFaceShape", "calculateFace")))
                && stockJoin();
    }

    private static boolean stockJoin() {
        // CreativeCore's injected branch immediately returns unless one operand is its
        // BoxesVoxelShape. Neither exact stock classes nor the two fixed support boxes can be one.
        return unchanged(ForeignMixins.touchingExcept("net.minecraft.world.phys.shapes.Shapes", Set.of("joinIsNotEmpty"),
                "team.creative.creativecore.mixin.ShapesMixin"));
    }
}
