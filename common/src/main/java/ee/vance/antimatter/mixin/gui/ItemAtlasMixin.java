package ee.vance.antimatter.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.modern.GuiItems;
import net.minecraft.client.gui.render.GuiItemAtlas;
import net.minecraft.client.renderer.item.TrackingItemStackRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Items that move are drawn together, after all of them have a place (see {@link GuiItems}). */
@Mixin(GuiItemAtlas.class)
abstract class ItemAtlasMixin {
    @Shadow @Final private int slotTextureSize;

    @WrapMethod(method = "getOrUpdate")
    private GuiItemAtlas.SlotView antimatter$moving(TrackingItemStackRenderState item, Operation<GuiItemAtlas.SlotView> game) {
        GuiItemAtlas.SlotView v = GuiItems.place(item, slotTextureSize);
        return v != null ? v : game.call(item);
    }
}
