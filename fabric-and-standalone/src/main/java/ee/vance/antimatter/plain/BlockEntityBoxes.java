package ee.vance.antimatter.plain;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.phys.AABB;

/** How far each of Minecraft's own block entities draws outside its block. Anything not listed is never culled by its box. */
public final class BlockEntityBoxes {
    public static final AABB INFINITE = new AABB(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY,
            Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);

    private BlockEntityBoxes() {
    }

    public static AABB of(BlockEntity e) {
        BlockPos p = e.getBlockPos();
        if (e instanceof ChestBlockEntity || e instanceof EnderChestBlockEntity || e instanceof SignBlockEntity || e instanceof SkullBlockEntity
                || e instanceof ShulkerBoxBlockEntity || e instanceof LecternBlockEntity || e instanceof EnchantingTableBlockEntity
                || e instanceof CampfireBlockEntity || e instanceof BellBlockEntity || e instanceof DecoratedPotBlockEntity
                || e instanceof BrushableBlockEntity) {
            return new AABB(p).inflate(1.0);
        }
        if (e instanceof BannerBlockEntity || e instanceof BedBlockEntity || e instanceof ConduitBlockEntity) {
            return new AABB(p).inflate(2.0);
        }
        return INFINITE;
    }
}
