package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.item.crafting.CraftingManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.item.crafting.*;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.world.World;

@Mixin(CraftingManager.class)
abstract class Crafting {
    @Inject(method = "findMatchingRecipe", at = @At("HEAD"), cancellable = true)
    private void am$recipe(InventoryCrafting grid, World world, CallbackInfoReturnable<net.minecraft.item.ItemStack> ci) {
        if (!Feature.SIM_RECIPES.on()) return;
        int filled = 0;
        for (int i = 0; i < grid.getSizeInventory(); i++) if (grid.getStackInSlot(i) != null) filled++;
        if (filled == 2) return;
        for (Object entry : ((CraftingManager) (Object) this).getRecipeList()) {
            IRecipe candidate = (IRecipe) entry;
            if (candidate.getClass() == ShapelessRecipes.class && candidate.getRecipeSize() != filled) continue;
            if (candidate.getClass() == ShapedRecipes.class && candidate.getRecipeSize() < filled) continue;
            if (candidate.matches(grid, world)) {
                ci.setReturnValue(candidate.getCraftingResult(grid));
                return;
            }
        }
        ci.setReturnValue(null);
    }
}
