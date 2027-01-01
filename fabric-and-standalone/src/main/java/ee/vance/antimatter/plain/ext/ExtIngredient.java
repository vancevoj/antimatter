package ee.vance.antimatter.plain.ext;

/** Small additions to Minecraft's own class, the same answers a game without other mods always gives. */
public interface ExtIngredient {
    default boolean antimatter$isCustom() { return false; }
    default Object antimatter$getCustomIngredient() { return null; }
    default net.minecraft.world.item.crafting.Ingredient.Value[] getValues() { return ((net.minecraft.world.item.crafting.Ingredient) this).values; }
}
