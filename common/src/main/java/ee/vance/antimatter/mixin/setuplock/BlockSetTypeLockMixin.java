package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code BlockSetType}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(BlockSetType.class)
public abstract class BlockSetTypeLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/world/level/block/state/properties/BlockSetType;)Lnet/minecraft/world/level/block/state/properties/BlockSetType;", require = 0)
    private static net.minecraft.world.level.block.state.properties.BlockSetType antimatter$lock(net.minecraft.world.level.block.state.properties.BlockSetType value, Operation<net.minecraft.world.level.block.state.properties.BlockSetType> original) {
        boolean held = SetupLock.enter(SetupLock.Site.BLOCK_SET_TYPES);
        try {
            return original.call(value);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
