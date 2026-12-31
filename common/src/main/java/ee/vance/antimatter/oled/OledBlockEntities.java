package ee.vance.antimatter.oled;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.oledthings.BellOledAccess;
import ee.vance.antimatter.mixin.oledthings.BlockEntityIdleOledAccess;
import ee.vance.antimatter.mixin.oledthings.ChestOledAccess;
import ee.vance.antimatter.mixin.oledthings.EnderChestOledAccess;
import ee.vance.antimatter.mixin.oledthings.ShulkerOledAccess;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ChestLidController;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;

/**
 * Client block entity animation ticks that would change nothing are not run ({@code oled.entities}).
 *
 * <p>The client ticks every chest, ender chest, shulker box and bell 20 times a second only to move a lid or a bell
 * swing. At rest that tick is a no-op: a chest lid fully closed (or open) with last tick's value equal to this tick's,
 * a shulker box closed (or open) with both progress values at the end, a bell not shaking or resonating. Such a tick
 * is not run, and neither is the dispatch around it (block state lookup, validity check, profiler). The state is the
 * same as after vanilla's tick, so whatever reads it next (the renderer when the block comes into view, a block event
 * that starts the lid moving) sees exactly vanilla's values; a moving lid ticks as usual, seen or not. Only the
 * vanilla classes themselves (not subclasses), and only while no other mod patches their tick code.
 */
public final class OledBlockEntities {
    private static boolean checked;
    private static boolean usable;
    private static long skipped;

    private OledBlockEntities() {
    }

    public static boolean idle(BlockEntity be) {
        try {
            var level = be.getLevel();
            if (level == null || !level.isClientSide() || !usable()) {
                return false;
            }
            Class<?> c = be.getClass();
            boolean idle;
            if (c == ChestBlockEntity.class || c == TrappedChestBlockEntity.class) {
                idle = lidAtRest(((ChestOledAccess) be).antimatter$lid());
            } else if (c == EnderChestBlockEntity.class) {
                idle = lidAtRest(((EnderChestOledAccess) be).antimatter$lid());
            } else if (c == ShulkerBoxBlockEntity.class) {
                ShulkerBoxBlockEntity s = (ShulkerBoxBlockEntity) be;
                ShulkerOledAccess a = (ShulkerOledAccess) s;
                var st = s.getAnimationStatus();
                idle = st == ShulkerBoxBlockEntity.AnimationStatus.CLOSED && a.antimatter$progress() == 0.0F && a.antimatter$progressOld() == 0.0F
                        || st == ShulkerBoxBlockEntity.AnimationStatus.OPENED && a.antimatter$progress() == 1.0F && a.antimatter$progressOld() == 1.0F;
            } else if (c == BellBlockEntity.class) {
                BellBlockEntity b = (BellBlockEntity) be;
                idle = !b.shaking && b.ticks < 5 && !((BellOledAccess) b).antimatter$resonating();
            } else {
                return false;
            }
            if (idle) {
                skipped++;
            }
            return idle;
        } catch (Throwable t) {
            Guard.fail(Feature.OLED_ENTITIES, t);
            return false;
        }
    }

    private static boolean lidAtRest(ChestLidController lid) {
        BlockEntityIdleOledAccess a = (BlockEntityIdleOledAccess) lid;
        float o = a.antimatter$openness();
        return o == a.antimatter$oOpenness() && o == (a.antimatter$open() ? 1.0F : 0.0F);
    }

    private static boolean usable() {
        if (!checked) {
            checked = true;
            String f = null;
            String[][] spots = {{"net/minecraft/world/level/block/entity/ChestBlockEntity", "lidAnimateTick"},
                    {"net/minecraft/world/level/block/entity/ChestLidController", "tickLid"},
                    {"net/minecraft/world/level/block/entity/EnderChestBlockEntity", "lidAnimateTick"},
                    {"net/minecraft/world/level/block/entity/ShulkerBoxBlockEntity", "updateAnimation"},
                    {"net/minecraft/world/level/block/entity/ShulkerBoxBlockEntity", "tick"},
                    {"net/minecraft/world/level/block/entity/BellBlockEntity", "clientTick"},
                    {"net/minecraft/world/level/block/entity/BellBlockEntity", "tick"}};
            for (String[] s : spots) {
                String x = ForeignPatches.touching(s[0], s[1]);
                if (x != null) {
                    f = (f == null ? "" : f + " ") + x;
                }
            }
            usable = f == null;
            if (!usable) {
                Log.info("OLED block entities: idle tick skip off, other mods patch those ticks: " + f);
            }
        }
        return usable;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "oled block entities: %d idle client animation ticks not run (chest lids, shulker boxes, bells at rest)", skipped);
    }
}
