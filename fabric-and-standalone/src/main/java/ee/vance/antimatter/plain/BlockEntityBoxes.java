package ee.vance.antimatter.plain;

import ee.vance.antimatter.cull.EntityCull;
import java.util.Iterator;
import java.util.NoSuchElementException;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.phys.AABB;

/** How far each of Minecraft's own block entities draws outside its block. Anything not listed is never culled by its box. */
public final class BlockEntityBoxes {
    public static final AABB INFINITE = new AABB(Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY,
            Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY);

    private BlockEntityBoxes() {
    }

    // Only immutable coordinates are retained, never block entities or worlds.
    private static final AABB[] recent = new AABB[2048];

    private static AABB bounds(BlockPos pos, int radius) {
        int slot = pos.hashCode() & (recent.length - 1);
        double x = pos.getX(), y = pos.getY(), z = pos.getZ();
        AABB cached = recent[slot];
        if (cached != null && cached.minX == x - radius && cached.minY == y - radius
                && cached.minZ == z - radius && cached.maxX == x + radius + 1) return cached;
        return recent[slot] = new AABB(x - radius, y - radius, z - radius, x + radius + 1, y + radius + 1, z + radius + 1);
    }

    public static AABB of(BlockEntity e) {
        BlockPos p = e.getBlockPos();
        if (e instanceof ChestBlockEntity || e instanceof EnderChestBlockEntity || e instanceof SignBlockEntity || e instanceof SkullBlockEntity
                || e instanceof ShulkerBoxBlockEntity || e instanceof LecternBlockEntity || e instanceof EnchantingTableBlockEntity
                || e instanceof CampfireBlockEntity || e instanceof BellBlockEntity || e instanceof DecoratedPotBlockEntity
                || e instanceof BrushableBlockEntity) {
            return bounds(p, 1);
        }
        if (e instanceof BannerBlockEntity || e instanceof BedBlockEntity || e instanceof ConduitBlockEntity) {
            return bounds(p, 2);
        }
        return INFINITE;
    }

    public static boolean visible(LevelRenderer level, BlockEntityRenderDispatcher dispatcher, Frustum frustum, BlockEntity entity) {
        var renderer = dispatcher.getRenderer(entity);
        if (renderer == null || !renderer.getClass().getName().startsWith("net.minecraft.")) return true;
        AABB box = of(entity);
        return (box == INFINITE || frustum.isVisible(box)) && !EntityCull.blockEntityHidden(level, dispatcher, entity);
    }

    /** Test each block immediately before the game would set up its pose and breaking overlay.
     * Never reorder the section, retain a world between frames, or cache visibility. */
    public static Iterator<BlockEntity> visible(LevelRenderer level, BlockEntityRenderDispatcher dispatcher,
                                                 Frustum frustum, Iterator<BlockEntity> blocks) {
        return new Iterator<>() {
            private BlockEntity next;

            @Override public boolean hasNext() {
                while (next == null && blocks.hasNext()) {
                    BlockEntity be = blocks.next();
                    if (visible(level, dispatcher, frustum, be)) next = be;
                }
                return next != null;
            }

            @Override public BlockEntity next() {
                if (!hasNext()) throw new NoSuchElementException();
                BlockEntity result = next;
                next = null;
                return result;
            }
        };
    }
}
