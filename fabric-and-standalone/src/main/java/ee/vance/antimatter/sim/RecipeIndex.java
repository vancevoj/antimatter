package ee.vance.antimatter.sim;

import com.google.common.collect.ImmutableCollection;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.recipes.IngredientAccess;
import ee.vance.antimatter.mixin.recipes.SmithingTransformAccess;
import ee.vance.antimatter.mixin.recipes.SmithingTrimAccess;
import ee.vance.antimatter.probe.Watch;
import net.minecraft.Util;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.CampfireCookingRecipe;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmithingRecipeInput;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.item.crafting.SmithingTrimRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.item.crafting.StonecutterRecipe;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.crafting.CompoundIngredient;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Recipe lookups by candidate list (feature sim.recipes, T1).
 *
 * <p>Vanilla answers {@code getRecipeFor} and {@code getRecipesFor} by calling {@code matches} on every recipe of the
 * type in order (thousands of crafting recipes on a big pack) whenever the last recipe does not match again: every
 * crafting grid change, every furnace whose input changed or cannot smelt, every crafter, every modded machine that asks.
 * Here only the recipes that can match are tested, in vanilla's order, and vanilla's own code still runs around them
 * (the empty input check, the last recipe shortcut, the filter, the sort).
 *
 * <p>Which recipes can match: only the exact vanilla classes whose {@code matches} is known (shaped, shapeless, the four
 * cooking kinds, stonecutting, both smithing kinds) are filed; each tests every one of its non-empty ingredients
 * against one input stack, and a plain (not custom) ingredient accepts exactly the stacks whose item is the item of one
 * of its {@code getItems()} stacks (NeoForge's compound ingredient, which a list in a recipe file becomes, accepts what
 * any of its children accepts). So such a recipe can only match an input holding an item of that set, and files itself
 * under the items of its rarest ingredient. Everything else (special recipes, subclasses, mods' recipe classes, other
 * custom ingredients such as data component ones, empty or air-holding ingredients) is a candidate for every input.
 *
 * <p>Safety: the index of a type is tied to the very collection vanilla's map returns for it (an immutable list; a mod
 * that swaps the map gets a new index, a mutable map gets none). It is built only once the tags of the data it came
 * from are bound, in the background (vanilla answers until it is ready), and never makes an ingredient resolve its
 * stacks earlier than vanilla would: stacks already resolved are read as they are, the others from the ingredient's
 * item and tag values the way they will resolve. Another mod's mixin on the
 * classes this reasons about takes those classes out (or the whole feature). The first 64 lookups of every index and
 * one in 4096 after that are also answered by vanilla's full scan; any difference switches the feature off for the
 * session and vanilla answers from then on.
 */
public final class RecipeIndex {
    private static final int SHAPED = 1, SHAPELESS = 2, COOKING = 3, SINGLE = 4, SMITHING = 5;
    private static final Map<Class<?>, Integer> KIND = Map.of(
            ShapedRecipe.class, SHAPED, ShapelessRecipe.class, SHAPELESS,
            SmeltingRecipe.class, COOKING, BlastingRecipe.class, COOKING, SmokingRecipe.class, COOKING,
            CampfireCookingRecipe.class, COOKING, StonecutterRecipe.class, SINGLE,
            SmithingTransformRecipe.class, SMITHING, SmithingTrimRecipe.class, SMITHING);
    private static final Class<?>[] INPUT = {null, CraftingInput.class, CraftingInput.class, SingleRecipeInput.class,
            SingleRecipeInput.class, SmithingRecipeInput.class};
    /** Index (built, possibly useless) marker for "no index for this collection". */
    private static final Index NONE = new Index(null, null, null, 0);
    private static final int CHECK_FIRST = 64;
    private static final int CHECK_EVERY = 4095;

    /** Moves whenever tags are bound (server data load, tags from the server on the client). */
    private static volatile int tagEpoch;
    /** 0 not checked yet, 1 ready, -1 off for the session. */
    private static volatile int state;
    /** Kinds another mod's mixin took out (index by kind). */
    private static final boolean[] kindOff = new boolean[6];
    /** Item and tag values may be read directly (no other mod changes what they list). */
    private static boolean directValues = true;
    /** NeoForge's compound ingredient keeps its test (any child's test). */
    private static boolean compoundOk = true;

    // Stats, counted only while someone looks (probe.Watch).
    static long lookups, tested, full, checks, differences, builds, buildNs;

    private RecipeIndex() {
    }

    /** Implemented by RecipeManager (mixin): its per-manager store. */
    public interface Owner {
        Store antimatter$recipeStore();
    }

    /** Per RecipeManager: one entry per recipe type asked for. */
    public static final class Store {
        final ConcurrentHashMap<RecipeType<?>, Entry> types = new ConcurrentHashMap<>();
        /** An index may be built once {@link #tagEpoch} reaches this. */
        volatile int needEpoch;

        /** New recipe data: from data files (tags are bound after it) or handed over whole (tags already bound). */
        public void loaded(boolean waitForTags) {
            types.clear();
            needEpoch = waitForTags ? tagEpoch + 1 : 0;
        }
    }

    static final class Entry {
        final Collection<?> source;
        volatile List<?> all;
        volatile Index index;
        final AtomicBoolean building = new AtomicBoolean();

        Entry(Collection<?> source) {
            this.source = source;
        }
    }

    static final class Index {
        final Object[] holders;
        final PostingIndex postings;
        final Class<?> input;
        final int alwaysCount;
        long asked;

        Index(Object[] holders, PostingIndex postings, Class<?> input, int alwaysCount) {
            this.holders = holders;
            this.postings = postings;
            this.input = input;
            this.alwaysCount = alwaysCount;
        }
    }

    public static void init() {
        NeoForge.EVENT_BUS.addListener(TagsUpdatedEvent.class, e -> tagEpoch++);
        SimSetup.addLines(RecipeIndex::lines);
    }

    /** {@code getRecipeFor}: the recipes vanilla's scan for the first match walks (vanilla's own list when unsure). */
    public static Collection<?> forFirst(Object manager, RecipeType<?> type, Collection<?> original, RecipeInput input, Level level) {
        if (!Feature.SIM_RECIPES.on()) {
            return original;
        }
        Index ix;
        Collection<?> picked;
        try {
            ix = index(manager, type, original);
            if (ix == null || input.getClass() != ix.input) {
                return original;
            }
            picked = pick(ix, input);
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_RECIPES, t);
            return original;
        }
        if (check(ix)) {
            // Vanilla's scan first (the same matches calls vanilla makes), then the candidates' scan.
            Object a = firstMatch(original, input, level);
            Object b = firstMatch(picked, input, level);
            if (a != b) {
                return differs(type, input, "first " + name(a) + " vanilla, " + name(b) + " index", original);
            }
            checked();
        }
        return picked;
    }

    /** {@code getRecipesFor}: every recipe that can match, in vanilla's order (vanilla filters and sorts them). */
    public static Collection<?> forAll(Object manager, RecipeType<?> type, Collection<?> original, RecipeInput input, Level level) {
        if (!Feature.SIM_RECIPES.on()) {
            return original;
        }
        Index ix;
        Collection<?> picked;
        try {
            ix = index(manager, type, original);
            if (ix == null || input.getClass() != ix.input) {
                return original;
            }
            picked = pick(ix, input);
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_RECIPES, t);
            return original;
        }
        if (check(ix)) {
            List<Object> a = allMatches(original, input, level);
            List<Object> b = allMatches(picked, input, level);
            if (!sameList(a, b)) {
                return differs(type, input, "all " + a.size() + " vanilla, " + b.size() + " index", original);
            }
            checked();
        }
        return picked;
    }

    /** {@code getAllRecipesFor}: the copy made for this exact collection before (an immutable list), or null. */
    public static List<?> copied(Object manager, RecipeType<?> type, Collection<?> source) {
        if (!Feature.SIM_RECIPES.on() || !(source instanceof ImmutableCollection<?>)) {
            return null;
        }
        Entry e = ((Owner) manager).antimatter$recipeStore().types.get(type);
        return e != null && e.source == source ? e.all : null;
    }

    /** Keeps vanilla's immutable copy of this exact collection for the next {@code getAllRecipesFor}. */
    public static List<?> keepCopy(Object manager, RecipeType<?> type, Collection<?> source, List<?> copy) {
        if (Feature.SIM_RECIPES.on() && source instanceof ImmutableCollection<?>) {
            entry(((Owner) manager).antimatter$recipeStore(), type, source).all = copy;
        }
        return copy;
    }

    private static Entry entry(Store s, RecipeType<?> type, Collection<?> source) {
        Entry e = s.types.get(type);
        if (e == null || e.source != source) {
            e = new Entry(source);
            s.types.put(type, e);
        }
        return e;
    }

    /** The index of this exact collection, built on first need; null when vanilla's list must be used. */
    private static Index index(Object manager, RecipeType<?> type, Collection<?> original) {
        // A mutable map could change under the index; an empty list has nothing to skip.
        if (!(original instanceof ImmutableCollection<?>) || original.size() < 2) {
            return null;
        }
        Store s = ((Owner) manager).antimatter$recipeStore();
        Entry e = entry(s, type, original);
        Index ix = e.index;
        if (ix == null) {
            if (tagEpoch < s.needEpoch || !ready() || !e.building.compareAndSet(false, true)) {
                return null;
            }
            // Built off the asking thread (vanilla answers meanwhile): reads only the immutable recipe list, the
            // ingredients' values and stacks they already resolved, and the bound tags; writes nothing they own.
            Runnable job = () -> {
                Index b;
                try {
                    b = build(original);
                } catch (Throwable t) {
                    Log.warn("sim.recipes: no index for " + BuiltInRegistries.RECIPE_TYPE.getKey(type) + " (" + t + "), vanilla's scan answers");
                    b = NONE;
                }
                e.index = b;
            };
            Util.backgroundExecutor().execute(job);
            return null;
        }
        return ix == NONE ? null : ix;
    }

    private static Index build(Collection<?> source) {
        long t0 = System.nanoTime();
        Object[] holders = source.toArray();
        List<List<Object[]>> sets = new ArrayList<>(holders.length);
        Class<?> input = null;
        boolean mixed = false;
        for (Object h : holders) {
            Recipe<?> r = ((RecipeHolder<?>) h).value();
            Integer kind = KIND.get(r.getClass());
            List<Object[]> keys = null;
            if (kind != null && !kindOff[kind]) {
                try {
                    keys = keySets(r, kind);
                } catch (Throwable t) {
                    // An ingredient that cannot list its items: the recipe stays a candidate for every input.
                }
            }
            sets.add(keys);
            if (keys != null) {
                if (input == null) {
                    input = INPUT[kind];
                } else if (input != INPUT[kind]) {
                    mixed = true;
                }
            }
        }
        Index ix;
        if (input == null || mixed) {
            ix = NONE;
        } else {
            PostingIndex p = PostingIndex.build(sets);
            ix = new Index(holders, p, input, p.alwaysCount());
        }
        long ns = System.nanoTime() - t0;
        if (Watch.on()) {
            builds++;
            buildNs += ns;
        }
        return ix;
    }

    /** The item sets of the recipe's plain, non-empty ingredients (each must be met by one input stack). */
    private static List<Object[]> keySets(Recipe<?> r, int kind) {
        List<Ingredient> ings;
        if (kind == SMITHING) {
            ings = r instanceof SmithingTransformRecipe t
                    ? List.of(((SmithingTransformAccess) t).antimatter$template(), ((SmithingTransformAccess) t).antimatter$base(), ((SmithingTransformAccess) t).antimatter$addition())
                    : List.of(((SmithingTrimAccess) r).antimatter$template(), ((SmithingTrimAccess) r).antimatter$base(), ((SmithingTrimAccess) r).antimatter$addition());
        } else {
            ings = r.getIngredients();
        }
        List<Object[]> out = null;
        IdentityHashMap<Ingredient, Boolean> seen = new IdentityHashMap<>();
        for (Ingredient ing : ings) {
            if (ing == null || ing.isEmpty() || seen.put(ing, Boolean.TRUE) != null) {
                continue;
            }
            Object[] items = items(ing);
            if (items != null) {
                if (out == null) {
                    out = new ArrayList<>(2);
                }
                out.add(items);
            }
        }
        return out;
    }

    /**
     * The distinct items {@code ing.test} accepts (its loop: a stack's item equal to the item of a stack of
     * {@code getItems()}), or null when it may accept an empty stack (air listed), lists nothing, or holds a kind of
     * value we cannot read. {@code getItems()} itself is never called: it would fix the ingredient's stacks earlier
     * than vanilla does. Stacks it already fixed are used as they are; otherwise they are read the way
     * {@code getItems()} will make them: an item value's item, a tag value's items (a barrier for an empty tag).
     */
    private static Object[] items(Ingredient ing) {
        List<Item> found = new ArrayList<>(4);
        return collect(ing, found, 0) ? distinct(found) : null;
    }

    /**
     * Adds the items {@code ing} accepts; false when they cannot be listed exactly. A NeoForge compound ingredient
     * (what a list of ingredients in a recipe file becomes) accepts what any of its children accepts; every other
     * custom ingredient (data components, differences, mods' own) cannot be listed.
     */
    private static boolean collect(Ingredient ing, List<Item> found, int depth) {
        if (ing.antimatter$isCustom()) {
            if (!compoundOk || depth > 8 || !(ing.antimatter$getCustomIngredient() instanceof CompoundIngredient c) || c.getClass() != CompoundIngredient.class) {
                return false;
            }
            for (Ingredient child : c.children()) {
                if (child == null || child.isEmpty() || !collect(child, found, depth + 1)) {
                    return false;
                }
            }
            return true;
        }
        ItemStack[] cached = ((IngredientAccess) (Object) ing).antimatter$itemStacks();
        if (cached != null) {
            for (ItemStack s : cached) {
                found.add(s.getItem());
            }
        } else {
            if (!directValues) {
                return false;
            }
            for (Ingredient.Value v : ing.getValues()) {
                if (v instanceof Ingredient.ItemValue iv) {
                    found.add(iv.item().getItem());
                } else if (v instanceof Ingredient.TagValue tv) {
                    int before = found.size();
                    for (Holder<Item> h : BuiltInRegistries.ITEM.getTagOrEmpty(tv.tag())) {
                        found.add(new ItemStack(h).getItem());
                    }
                    if (found.size() == before) {
                        found.add(Items.BARRIER);
                    }
                } else {
                    return false;
                }
            }
        }
        return true;
    }

    private static Object[] distinct(List<Item> found) {
        if (found.isEmpty()) {
            return null;
        }
        Object[] out = new Object[found.size()];
        int n = 0;
        outer:
        for (Item it : found) {
            if (it == Items.AIR) {
                return null;
            }
            for (int i = 0; i < n; i++) {
                if (out[i] == it) {
                    continue outer;
                }
            }
            out[n++] = it;
        }
        return n == out.length ? out : java.util.Arrays.copyOf(out, n);
    }

    /** The candidates for this input, in vanilla's order. */
    private static Collection<?> pick(Index ix, RecipeInput input) {
        int size = input.size();
        Object[] keys = new Object[size];
        int n = 0;
        outer:
        for (int i = 0; i < size; i++) {
            ItemStack s = input.getItem(i);
            if (s.isEmpty()) {
                continue;
            }
            Item it = s.getItem();
            for (int j = 0; j < n; j++) {
                if (keys[j] == it) {
                    continue outer;
                }
            }
            keys[n++] = it;
        }
        int[] pos = ix.postings.candidates(keys, n);
        if (Watch.on()) {
            lookups++;
            tested += pos.length;
            full += ix.holders.length;
        }
        return pos.length == 0 ? List.of() : new Picked(ix.holders, pos);
    }

    /** A read-only view of the chosen holders. */
    private static final class Picked extends AbstractList<Object> implements RandomAccess {
        private final Object[] holders;
        private final int[] pos;

        Picked(Object[] holders, int[] pos) {
            this.holders = holders;
            this.pos = pos;
        }

        @Override
        public Object get(int i) {
            return holders[pos[i]];
        }

        @Override
        public int size() {
            return pos.length;
        }
    }

    private static boolean check(Index ix) {
        long n = ix.asked++;
        return n < CHECK_FIRST || (n & CHECK_EVERY) == 0;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object firstMatch(Collection<?> c, RecipeInput input, Level level) {
        for (Object h : c) {
            if (((Recipe) ((RecipeHolder<?>) h).value()).matches(input, level)) {
                return h;
            }
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<Object> allMatches(Collection<?> c, RecipeInput input, Level level) {
        List<Object> out = new ArrayList<>(4);
        for (Object h : c) {
            if (((Recipe) ((RecipeHolder<?>) h).value()).matches(input, level)) {
                out.add(h);
            }
        }
        return out;
    }

    private static boolean sameList(List<Object> a, List<Object> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i) != b.get(i)) {
                return false;
            }
        }
        return true;
    }

    private static void checked() {
        if (Watch.on()) {
            checks++;
        }
    }

    private static Collection<?> differs(RecipeType<?> type, RecipeInput input, String what, Collection<?> original) {
        differences++;
        StringBuilder sb = new StringBuilder();
        sb.append(BuiltInRegistries.RECIPE_TYPE.getKey(type)).append(" input [");
        for (int i = 0; i < input.size(); i++) {
            ItemStack s = input.getItem(i);
            sb.append(i == 0 ? "" : ", ").append(s.isEmpty() ? "-" : BuiltInRegistries.ITEM.getKey(s.getItem()) + (s.getComponentsPatch().isEmpty() ? "" : "+data"));
        }
        sb.append("]: ").append(what);
        Guard.disable(Feature.SIM_RECIPES, "a lookup answered differently from vanilla's scan (" + sb + "), vanilla answers from now on");
        return original;
    }

    private static String name(Object holder) {
        return holder == null ? "none" : String.valueOf(((RecipeHolder<?>) holder).id());
    }

    /** Once: another mod's mixins on the classes the index reasons about take them (or everything) out. */
    private static boolean ready() {
        int s = state;
        if (s == 0) {
            s = checkMixins();
        }
        return s > 0 && Feature.SIM_RECIPES.on();
    }

    private static synchronized int checkMixins() {
        if (state != 0) {
            return state;
        }
        int s = 1;
        try {
            Set<String> matches = Set.of("matches", "getIngredients");
            String who = ForeignMixins.touching("net.minecraft.world.item.crafting.Ingredient", Set.of("test", "getItems", "isEmpty", "isCustom"));
            String rm = "net.minecraft.world.item.crafting.RecipeManager";
            if (who == null) {
                who = ForeignMixins.touchingCall(rm, "getRecipeFor", Set.of("byType"));
            }
            if (who == null) {
                who = ForeignMixins.touchingCall(rm, "getRecipesFor", Set.of("byType"));
            }
            if (who == null) {
                who = ForeignMixins.touchingCall(rm, "getAllRecipesFor", Set.of("byType", "copyOf"));
            }
            if (who != null) {
                Guard.disable(Feature.SIM_RECIPES, "another mod changes ingredient tests or recipe lookups (" + who + ")");
                s = -1;
            } else {
                String values = ForeignMixins.touching("net.minecraft.world.item.crafting.Ingredient$ItemValue", Set.of("getItems", "item"));
                if (values == null) {
                    values = ForeignMixins.touching("net.minecraft.world.item.crafting.Ingredient$TagValue", Set.of("getItems", "tag"));
                }
                String compound = ForeignMixins.touching("net.neoforged.neoforge.common.crafting.CompoundIngredient", Set.of("test", "children"));
                if (compound != null) {
                    compoundOk = false;
                    Log.info("sim.recipes: ingredient lists stay candidates for every input (another mod's mixin: " + compound + ")");
                }
                if (values != null) {
                    directValues = false;
                    Log.info("sim.recipes: only ingredients that already listed their items are filed (another mod's mixin: " + values + ")");
                }
                Set<String> craftIn = Set.of("getItem", "size", "items", "ingredientCount", "width", "height", "isEmpty");
                off(SHAPED, ForeignMixins.touching("net.minecraft.world.item.crafting.ShapedRecipe", matches), ForeignMixins.touching("net.minecraft.world.item.crafting.ShapedRecipePattern", Set.of("matches", "ingredients", "ingredientCount")),
                        ForeignMixins.touching("net.minecraft.world.item.crafting.CraftingInput", craftIn));
                off(SHAPELESS, ForeignMixins.touching("net.minecraft.world.item.crafting.ShapelessRecipe", matches), ForeignMixins.touching("net.minecraft.world.item.crafting.CraftingInput", craftIn),
                        ForeignMixins.touching("net.minecraft.world.entity.player.StackedContents", Set.of()),
                        ForeignMixins.touching("net.minecraft.world.entity.player.StackedContents$RecipePicker", Set.of()),
                        ForeignMixins.touching("net.neoforged.neoforge.common.util.RecipeMatcher", Set.of()));
                Set<String> singleIn = Set.of("item", "getItem", "size", "isEmpty");
                off(COOKING, ForeignMixins.touching("net.minecraft.world.item.crafting.AbstractCookingRecipe", matches), ForeignMixins.touching("net.minecraft.world.item.crafting.SmeltingRecipe", matches),
                        ForeignMixins.touching("net.minecraft.world.item.crafting.BlastingRecipe", matches), ForeignMixins.touching("net.minecraft.world.item.crafting.SmokingRecipe", matches),
                        ForeignMixins.touching("net.minecraft.world.item.crafting.CampfireCookingRecipe", matches), ForeignMixins.touching("net.minecraft.world.item.crafting.SingleRecipeInput", singleIn));
                off(SINGLE, ForeignMixins.touching("net.minecraft.world.item.crafting.SingleItemRecipe", matches), ForeignMixins.touching("net.minecraft.world.item.crafting.StonecutterRecipe", matches),
                        ForeignMixins.touching("net.minecraft.world.item.crafting.SingleRecipeInput", singleIn));
                Set<String> smithIn = Set.of("template", "base", "addition", "getItem", "size", "isEmpty");
                off(SMITHING, ForeignMixins.touching("net.minecraft.world.item.crafting.SmithingTransformRecipe", Set.of("matches")), ForeignMixins.touching("net.minecraft.world.item.crafting.SmithingTrimRecipe", Set.of("matches")),
                        ForeignMixins.touching("net.minecraft.world.item.crafting.SmithingRecipeInput", smithIn));
                Log.info("sim.recipes: recipe lookups test only the recipes that can match, in vanilla's order");
            }
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_RECIPES, t);
            s = -1;
        }
        state = s;
        return s;
    }

    private static void off(int kind, String... who) {
        for (String w : who) {
            if (w != null) {
                kindOff[kind] = true;
                Log.info("sim.recipes: " + new String[]{"", "shaped", "shapeless", "cooking", "stonecutting", "smithing"}[kind]
                        + " recipes stay candidates for every input (another mod's mixin: " + w + ")");
                return;
            }
        }
    }

    public static List<String> lines() {
        List<String> out = new ArrayList<>();
        if (!Feature.SIM_RECIPES.on() && state == 0) {
            return out;
        }
        out.add(String.format("recipes: %s, %d lookups narrowed, %.1f of %.0f recipes tested on average, %d checked against vanilla, %d differ, %d indexes (%.1f ms)",
                Feature.SIM_RECIPES.on() ? "on" : "off", lookups, lookups == 0 ? 0.0 : (double) tested / lookups,
                lookups == 0 ? 0.0 : (double) full / lookups, checks, differences, builds, buildNs / 1e6));
        return out;
    }
}
