package ee.vance.antimatter.mixin.recipes;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.sim.RecipeIndex;
import net.minecraft.world.Container;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;

@Mixin(RecipeManager.class)
abstract class ContainerRecipes {
    @Unique private final RecipeIndex.Store antimatter$recipes = new RecipeIndex.Store();

    @ModifyExpressionValue(method = {"getRecipeFor", "getRecipesFor"},
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/crafting/RecipeManager;byType(Lnet/minecraft/world/item/crafting/RecipeType;)Ljava/util/Map;"))
    private Map<?, ?> antimatter$candidates(Map<?, ?> source, @Local(argsOnly = true) RecipeType<?> type, @Local(argsOnly = true) Container input) {
        return antimatter$recipes.pick(source, type, input);
    }
}
