package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.world.level.block.FireBlock;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code FireBlock}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(FireBlock.class)
public abstract class FireBlockLockMixin {
    @WrapMethod(method = "setFlammable(Lnet/minecraft/world/level/block/Block;II)V", require = 0)
    private void antimatter$lock(net.minecraft.world.level.block.Block block, int encouragement, int flammability, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.FLAMMABLE);
        try {
            original.call(block, encouragement, flammability);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
