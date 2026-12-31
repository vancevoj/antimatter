package ee.vance.antimatter.memory;

import net.minecraft.world.phys.shapes.DiscreteVoxelShape;

/** Implemented on VoxelShape by mixin: read and replace its voxel grid. */
public interface ShapeSlot {
    DiscreteVoxelShape antimatter$voxels();

    void antimatter$voxels(DiscreteVoxelShape voxels);
}
