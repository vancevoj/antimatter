package ee.vance.antimatter.plain;

import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.phys.AABB;

/** How far each of Minecraft's own block entities draws outside its block. Anything not listed is never culled by its box. */
public final class BlockEntityBoxes {
    public static final AABB INFINITE = new AABB(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY,
            Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);

    private BlockEntityBoxes() {
    }
}
