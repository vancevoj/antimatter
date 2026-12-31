package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.world.level.block.state.properties.WoodType;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code WoodType}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(WoodType.class)
public abstract class WoodTypeLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/world/level/block/state/properties/WoodType;)Lnet/minecraft/world/level/block/state/properties/WoodType;", require = 0)
    private static net.minecraft.world.level.block.state.properties.WoodType antimatter$lock(net.minecraft.world.level.block.state.properties.WoodType woodType, Operation<net.minecraft.world.level.block.state.properties.WoodType> original) {
        boolean held = SetupLock.enter(SetupLock.Site.WOOD_TYPES);
        try {
            return original.call(woodType);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
