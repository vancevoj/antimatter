package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.client.renderer.Sheets;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code Sheets}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(Sheets.class)
public abstract class SheetsLockMixin {
    @WrapMethod(method = "addWoodType(Lnet/minecraft/world/level/block/state/properties/WoodType;)V", require = 0)
    private static void antimatter$lock(net.minecraft.world.level.block.state.properties.WoodType woodType, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.SIGN_MATERIALS);
        try {
            original.call(woodType);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
