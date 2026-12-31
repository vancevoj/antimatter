package ee.vance.antimatter.mixin.recipes;

import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** sim.recipes: the stacks an ingredient already resolved (what its test compares against from then on), or null. */
@Mixin(Ingredient.class)
public interface IngredientAccess {
    @Accessor("itemStacks")
    ItemStack[] antimatter$itemStacks();
}
