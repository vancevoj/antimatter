package ee.vance.antimatter.sim;

import com.google.common.collect.ImmutableMap;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.recipes.SmithingTransformAccess;
import ee.vance.antimatter.mixin.recipes.SmithingTrimAccess;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Narrow only the input to the game's own last-recipe check, matcher and sort. */
public final class RecipeIndex {
    private static final AtomicLong TAGS = new AtomicLong();
    private static final Set<Class<?>> VANILLA = Set.of(ShapedRecipe.class, ShapelessRecipe.class, SmeltingRecipe.class,
            BlastingRecipe.class, SmokingRecipe.class, CampfireCookingRecipe.class, StonecutterRecipe.class,
            SmithingTransformRecipe.class, SmithingTrimRecipe.class);
    private static final Set<Class<?>> CHANGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private RecipeIndex() {}

    static void init() {
        if (!Feature.SIM_RECIPES.on()) return;
        try {
            for (Class<?> kind : VANILLA) {
                for (Class<?> type = kind; type != null && type != Object.class; type = type.getSuperclass()) {
                    if (ForeignMixins.touching(type.getName(), Set.of("matches", "getIngredients")) != null) {
                        CHANGED.add(kind);
                        break;
                    }
                }
            }
            if (ForeignMixins.touching(Ingredient.class.getName(), Set.of("test", "getItems")) != null)
                CHANGED.addAll(VANILLA);
        } catch (Throwable broken) {
            Guard.fail(Feature.SIM_RECIPES, broken);
        }
    }

    public static void tagsChanged() { TAGS.incrementAndGet(); }

    // A map per recipe manager. Recipe replacement and tag rebinding independently invalidate it.
    public static final class Store {
        private final Map<RecipeType<?>, Index> types = new IdentityHashMap<>();

        public synchronized Map<?, ?> pick(Map<?, ?> original, RecipeType<?> type, Container input) {
            if (!Feature.SIM_RECIPES.on() || !(original instanceof ImmutableMap) || original.size() < 4 || input == null) return original;
            try {
                int size = input.getContainerSize();
                if (size <= 0) return original;
                int stop = type == RecipeType.CRAFTING ? size : 1;
                Item first = null;
                for (int i = 0; i < stop; i++) {
                    ItemStack stack = input.getItem(i);
                    if (!stack.isEmpty()) {
                        first = stack.getItem();
                        break;
                    }
                }
                if (first == null) return original;
                long epoch = TAGS.get();
                Index index = types.get(type);
                if (index == null || index.source != original || index.epoch != epoch) {
                    index = new Index(original, epoch);
                    types.put(type, index);
                }
                return index.pick(first);
            } catch (Throwable broken) {
                types.clear();
                Guard.fail(Feature.SIM_RECIPES, broken);
                return original;
            }
        }
    }

    private static final class Index {
        final Map<?, ?> source;
        final long epoch;
        final Map<Item, BitSet> slots = new IdentityHashMap<>();
        final BitSet unknown = new BitSet();
        final Map<Item, Map<?, ?>> views = new IdentityHashMap<>();
        final List<? extends Map.Entry<?, ?>> entries;

        Index(Map<?, ?> source, long epoch) {
            this.source = source;
            this.epoch = epoch;
            entries = List.copyOf(source.entrySet());
            for (int i = 0; i < entries.size(); i++) {
                Object value = entries.get(i).getValue();
                if (!(value instanceof Recipe<?> recipe) || !VANILLA.contains(value.getClass()) || CHANGED.contains(value.getClass())) {
                    unknown.set(i);
                    continue;
                }
                List<Ingredient> tests;
                if (recipe instanceof SmithingTransformAccess r) tests = List.of(r.antimatter$template());
                else if (recipe instanceof SmithingTrimAccess r) tests = List.of(r.antimatter$template());
                else tests = recipe.getIngredients();
                if (tests.isEmpty()) unknown.set(i);
                for (Ingredient ingredient : tests) {
                    if (ingredient == null || ingredient.getClass() != Ingredient.class) {
                        unknown.set(i);
                        break;
                    }
                    for (ItemStack stack : ingredient.getItems()) {
                        if (!stack.isEmpty()) slots.computeIfAbsent(stack.getItem(), k -> new BitSet()).set(i);
                    }
                }
            }
        }

        Map<?, ?> pick(Item item) {
            Map<?, ?> found = views.get(item);
            if (found != null) return found;
            BitSet selected = (BitSet) unknown.clone();
            BitSet listed = slots.get(item);
            if (listed != null) selected.or(listed);
            if (selected.cardinality() == entries.size()) return source;
            Map<Object, Object> kept = new LinkedHashMap<>();
            for (int p = selected.nextSetBit(0); p >= 0; p = selected.nextSetBit(p + 1)) {
                Map.Entry<?, ?> e = entries.get(p);
                kept.put(e.getKey(), e.getValue());
            }
            Map<?, ?> out = Collections.unmodifiableMap(kept);
            if (views.size() >= 256) views.clear();
            views.put(item, out);
            return out;
        }
    }
}
