package rip.antimatter.mixin.base;

import rip.antimatter.early.CreativeWarmup;
import net.minecraft.client.gui.inventory.GuiContainerCreative;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(GuiContainerCreative.class)
abstract class CreativeTabsReady {
    @Redirect(method = "setCurrentCreativeTab", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/creativetab/CreativeTabs;displayAllRelevantItems(Lnet/minecraft/util/NonNullList;)V"))
    private void am$fill(CreativeTabs tab, NonNullList<ItemStack> into) { CreativeWarmup.fill(tab, into); }
}
