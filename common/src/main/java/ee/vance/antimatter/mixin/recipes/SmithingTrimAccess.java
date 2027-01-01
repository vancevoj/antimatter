package ee.vance.antimatter.mixin.recipes;

import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.SmithingTrimRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** sim.recipes: the three ingredients {@code matches} tests. */
@Mixin(SmithingTrimRecipe.class)
public interface SmithingTrimAccess {
    @Accessor("template")
    Ingredient antimatter$template();

    @Accessor("base")
    Ingredient antimatter$base();

    @Accessor("addition")
    Ingredient antimatter$addition();
}
