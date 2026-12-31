package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.world.level.block.DispenserBlock;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code DispenserBlock}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(DispenserBlock.class)
public abstract class DispenserBlockLockMixin {
    @WrapMethod(method = "registerBehavior(Lnet/minecraft/world/level/ItemLike;Lnet/minecraft/core/dispenser/DispenseItemBehavior;)V", require = 0)
    private static void antimatter$lock1(net.minecraft.world.level.ItemLike item, net.minecraft.core.dispenser.DispenseItemBehavior behavior, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.DISPENSER);
        try {
            original.call(item, behavior);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }

    @WrapMethod(method = "registerProjectileBehavior(Lnet/minecraft/world/level/ItemLike;)V", require = 0)
    private static void antimatter$lock2(net.minecraft.world.level.ItemLike item, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.DISPENSER);
        try {
            original.call(item);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
