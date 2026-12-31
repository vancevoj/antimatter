package ee.vance.antimatter.mixin.gui;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Solo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.inventory.SlotWidget;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The description of the item under the mouse is written twenty times a second, and at once when the item or a key changed, instead of in every frame. */
@Mixin(SlotWidget.class)
abstract class SlotTooltipMixin {
    @Shadow @Final private Slot slot;
    @Shadow @Final protected Minecraft minecraft;
    @Unique private ItemStack antimatter$shown;
    @Unique private long antimatter$until;
    @Unique private int antimatter$keys;

    @Inject(method = "updateTooltip", at = @At("HEAD"), cancellable = true)
    private void antimatter$same(CallbackInfo ci) {
        if (!Feature.GUI_ATLAS.on() || !Solo.alone()) return;
        ItemStack now = slot.getItem();
        long time = System.nanoTime();
        int keys = (minecraft.hasShiftDown() ? 1 : 0) | (minecraft.hasControlDown() ? 2 : 0) | (minecraft.hasAltDown() ? 4 : 0) | (minecraft.options.advancedItemTooltips ? 8 : 0);
        if (antimatter$shown != null && time < antimatter$until && keys == antimatter$keys && ItemStack.matches(antimatter$shown, now)) {
            ci.cancel();
            return;
        }
        antimatter$shown = now.copy();
        antimatter$until = time + 50_000_000L;
        antimatter$keys = keys;
    }
}
