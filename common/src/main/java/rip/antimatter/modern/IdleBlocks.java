package rip.antimatter.modern;

import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import rip.antimatter.sim.ForeignMixins;
import net.minecraft.world.level.block.entity.BellBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.ChestLidController;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HangingSignBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;

import java.util.Set;

/**
 * Chests, signs, bells and shulker boxes tick on the client only to move a lid or a clapper. While nothing moves, their
 * tick writes down the numbers that are there already, after the game has looked up the block in the chunk to do it.
 */
public final class IdleBlocks {
    private static int state;

    private IdleBlocks() {
    }

    /** Whether the client tick of this block entity would change nothing. */
    public static boolean rests(BlockEntity b) {
        if (!Feature.CLIENT_IDLE_BLOCKS.on() || (state == 0 ? check() : state) < 0) return false;
        Class<?> c = b.getClass();
        boolean r = false;
        if (c == ChestBlockEntity.class || c == TrappedChestBlockEntity.class) r = shut(((ChestBlockEntity) b).chestLidController);
        else if (c == SignBlockEntity.class || c == HangingSignBlockEntity.class) r = ((SignBlockEntity) b).getPlayerWhoMayEdit() == null;
        else if (c == EnderChestBlockEntity.class) r = shut(((EnderChestBlockEntity) b).chestLidController);
        else if (c == ShulkerBoxBlockEntity.class) {
            ShulkerBoxBlockEntity s = (ShulkerBoxBlockEntity) b;
            r = s.getAnimationStatus() == ShulkerBoxBlockEntity.AnimationStatus.CLOSED && s.progress == 0 && s.progressOld == 0;
        } else if (c == BellBlockEntity.class) {
            BellBlockEntity s = (BellBlockEntity) b;
            r = !s.shaking && s.ticks == 0 && !s.resonating;
        }
        return r;
    }

    private static boolean shut(ChestLidController l) {
        return !l.shouldBeOpen && l.openness == 0 && l.oOpenness == 0;
    }

    /** Next to other mods: whoever adds something to these ticks wants them to run. */
    private static synchronized int check() {
        if (state != 0) return state;
        String who = null;
        for (String n : new String[]{"net.minecraft.world.level.block.entity.ChestBlockEntity", "net.minecraft.world.level.block.entity.EnderChestBlockEntity", "net.minecraft.world.level.block.entity.SignBlockEntity", "net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity", "net.minecraft.world.level.block.entity.BellBlockEntity"})
            if (who == null) who = ForeignMixins.touching(n, Set.of("lidAnimateTick", "tick", "clientTick", "updateAnimation", "getPlayerWhoMayEdit"));
        if (who == null) who = ForeignMixins.touching("net.minecraft.world.level.block.entity.ChestLidController", Set.of("tickLid"));
        if (who == null) who = ForeignMixins.touching("net.minecraft.world.level.chunk.LevelChunk$BoundTickingBlockEntity", Set.of("tick"));
        if (who != null) Log.info("tick.idleBlocks: off, another mod adds to block entity ticks (" + who + ")");
        return state = who == null ? 1 : -1;
    }
}
