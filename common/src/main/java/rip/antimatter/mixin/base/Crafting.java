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
    @Inject(method="findMatchingRecipe",at=@At("HEAD"),cancellable=true)
    private static void am$recipe(InventoryCrafting grid,World world,CallbackInfoReturnable<IRecipe> ci) {
        if (!Feature.SIM_RECIPES.on()) return;
        int filled=0;
        for (int i=0;i<grid.getSizeInventory();i++) if (!grid.getStackInSlot(i).isEmpty()) filled++;
        for (IRecipe candidate:CraftingManager.REGISTRY) {
            if (candidate.getClass()==ShapelessRecipes.class && candidate.getIngredients().size()!=filled) continue;
            if (candidate.getClass()==ShapedRecipes.class && !candidate.canFit(grid.getWidth(),grid.getHeight())) continue;
            if (candidate.matches(grid,world)) { ci.setReturnValue(candidate); return; }
        }
        ci.setReturnValue(null);
    }
}
