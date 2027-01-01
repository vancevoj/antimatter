package ee.vance.antimatter.mixin.recipes;

import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** sim.recipes: the three ingredients {@code matches} tests. */
@Mixin(SmithingTransformRecipe.class)
public interface SmithingTransformAccess {
    @Accessor("template")
    Ingredient antimatter$template();

    @Accessor("base")
    Ingredient antimatter$base();

    @Accessor("addition")
    Ingredient antimatter$addition();
}
