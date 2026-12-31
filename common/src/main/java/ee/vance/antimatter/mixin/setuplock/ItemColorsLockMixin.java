package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.client.color.item.ItemColors;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code ItemColors}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(ItemColors.class)
public abstract class ItemColorsLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/client/color/item/ItemColor;[Lnet/minecraft/world/level/ItemLike;)V", require = 0)
    private void antimatter$lock(net.minecraft.client.color.item.ItemColor color, net.minecraft.world.level.ItemLike[] items, Operation<Void> original) {
        boolean held = SetupLock.enter(SetupLock.Site.ITEM_COLORS);
        try {
            original.call(color, items);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
