package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.client.color.block.BlockColors;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code BlockColors}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(BlockColors.class)
public abstract class BlockColorsLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/client/color/block/BlockColor;[Lnet/minecraft/world/level/block/Block;)V", require = 0)
    private void antimatter$lock(net.minecraft.client.color.block.BlockColor color, net.minecraft.world.level.block.Block[] blocks, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.BLOCK_COLORS);
        try {
            original.call(color, blocks);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
