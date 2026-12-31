package ee.vance.antimatter.mixin.recipes;

import com.google.gson.JsonElement;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.sim.RecipeIndex;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * sim.recipes: vanilla's lookups walk only the recipes that can match. Only the list vanilla's scan walks is narrowed;
 * vanilla's own code (empty input check, last recipe shortcut, filter, sort) and every other mod's hooks run as before.
 */
@Mixin(RecipeManager.class)
public abstract class RecipeManagerMixin implements RecipeIndex.Owner {
    @Unique
    private final RecipeIndex.Store antimatter$store = new RecipeIndex.Store();

    @Override
    public RecipeIndex.Store antimatter$recipeStore() {
        return antimatter$store;
    }

    @Inject(method = "apply(Ljava/util/Map;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;)V", at = @At("TAIL"))
    private void antimatter$applied(Map<ResourceLocation, JsonElement> map, ResourceManager rm, ProfilerFiller profiler, CallbackInfo ci) {
        antimatter$store.loaded(true);
    }

    @Inject(method = "replaceRecipes", at = @At("TAIL"))
    private void antimatter$replaced(Iterable<RecipeHolder<?>> recipes, CallbackInfo ci) {
        antimatter$store.loaded(false);
    }

    @ModifyExpressionValue(method = "getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeType;Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/crafting/RecipeHolder;)Ljava/util/Optional;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/crafting/RecipeManager;byType(Lnet/minecraft/world/item/crafting/RecipeType;)Ljava/util/Collection;"))
    private Collection<?> antimatter$first(Collection<?> original, @Local(argsOnly = true) RecipeType<?> type, @Local(argsOnly = true) RecipeInput input, @Local(argsOnly = true) Level level) {
        return RecipeIndex.forFirst(this, type, original, input, level);
    }

    @ModifyExpressionValue(method = "getRecipesFor",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/crafting/RecipeManager;byType(Lnet/minecraft/world/item/crafting/RecipeType;)Ljava/util/Collection;"))
    private Collection<?> antimatter$all(Collection<?> original, @Local(argsOnly = true) RecipeType<?> type, @Local(argsOnly = true) RecipeInput input, @Local(argsOnly = true) Level level) {
        return RecipeIndex.forAll(this, type, original, input, level);
    }

    @WrapOperation(method = "getAllRecipesFor", at = @At(value = "INVOKE", target = "Ljava/util/List;copyOf(Ljava/util/Collection;)Ljava/util/List;"))
    private List<?> antimatter$copy(Collection<?> source, Operation<List<?>> original, @Local(argsOnly = true) RecipeType<?> type) {
        List<?> kept = RecipeIndex.copied(this, type, source);
        return kept != null ? kept : RecipeIndex.keepCopy(this, type, source, original.call(source));
    }
}
