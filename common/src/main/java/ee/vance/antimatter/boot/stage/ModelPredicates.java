package ee.vance.antimatter.boot.stage;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.mixin.modelpredicates.SelectorAccess;
import net.minecraft.client.renderer.block.model.multipart.Condition;
import net.minecraft.client.renderer.block.model.multipart.KeyValueCondition;
import net.minecraft.client.renderer.block.model.multipart.Selector;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Predicate;

/**
 * Minecraft visits the same selectors for every state of one block. A KeyValueCondition parses its final
 * strings against the definition's immutable property table. Keep its original predicate for this definition
 * only. It still reads the current state's property every time, including negated and multiple values.
 */
public final class ModelPredicates implements AutoCloseable {
    private static final ThreadLocal<ModelPredicates> CURRENT = new ThreadLocal<>();
    private static final Feature FEATURE = Feature.BOOT_MODEL_PREDICATES;
    private static final String GROUP = "net.minecraft.client.resources.model.BlockStateModelLoader$ModelGroupKey";
    private final ModelPredicates previous;
    private final IdentityHashMap<Condition, Predicate<BlockState>> parsed = new IdentityHashMap<>();
    private StateDefinition<?, ?> definition;
    private boolean allowed;
    private int hits, misses, empty;

    ModelPredicates() {
        previous = CURRENT.get();
        CURRENT.set(this);
    }

    public static ModelPredicates open() {
        if (!FEATURE.on()) {
            return null;
        }
        try {
            boolean hook = false;
            for (String target : List.of(GROUP, Selector.class.getName(), KeyValueCondition.class.getName(),
                    StateDefinition.class.getName(), BooleanProperty.class.getName(), DirectionProperty.class.getName(),
                    EnumProperty.class.getName(), IntegerProperty.class.getName())) {
                for (var mixin : ForeignPatches.registered(target)) {
                    String name = mixin.getClassName();
                    if (!name.startsWith("ee.vance.antimatter.mixin.")) {
                        Guard.disable(FEATURE, "other mixin on " + target + " (" + name + ")");
                        return null;
                    }
                    hook |= name.equals("ee.vance.antimatter.mixin.modelpredicates.ModelGroupKeyMixin");
                }
            }
            if (!hook) {
                Guard.disable(FEATURE, "model group hook metadata unavailable");
                return null;
            }
            return new ModelPredicates();
        } catch (Throwable t) {
            Guard.fail(FEATURE, t);
            return null;
        }
    }

    @Override
    public void close() {
        try {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
            Log.info("Model predicates: " + hits + " reused, " + misses + " parsed, " + empty + " empty tint lists");
        } catch (Throwable t) {
            Guard.fail(FEATURE, t);
        }
    }

    public static boolean emptyTints(Collection<Property<?>> properties) {
        // loadBlockStateDefinitions uses List.copyOf. A custom collection may have its own stream.
        if (properties == List.<Property<?>>of() && FEATURE.on()) {
            ModelPredicates scope = CURRENT.get();
            if (scope != null) {
                scope.empty++;
                return true;
            }
        }
        return false;
    }

    public static Predicate<BlockState> lookup(Selector selector, StateDefinition<?, ?> definition, Operation<Predicate<BlockState>> original) {
        ModelPredicates scope = CURRENT.get();
        if (scope != null && FEATURE.on() && selector != null && selector.getClass() == Selector.class) {
            Condition condition;
            try {
                condition = ((SelectorAccess) selector).antimatter$condition();
            } catch (Throwable t) {
                Guard.fail(FEATURE, t);
                condition = null;
            }
            return scope.resolve(selector, condition, definition, original);
        }
        return original.call(selector, definition);
    }

    Predicate<BlockState> resolve(Selector selector, Condition condition, StateDefinition<?, ?> next, Operation<Predicate<BlockState>> original) {
        if (condition == null || condition.getClass() != KeyValueCondition.class) {
            return original.call(selector, next);
        }
        Predicate<BlockState> hit;
        try {
            if (definition != next) {
                parsed.clear();
                allowed = false;
                definition = next;
                allowed = plain(next);
            }
            hit = parsed.get(condition);
        } catch (Throwable t) {
            Guard.fail(FEATURE, t);
            return original.call(selector, next);
        }
        if (!allowed) {
            return original.call(selector, next);
        }
        if (hit != null) {
            hits++;
            return hit;
        }
        // Parse outside our guards. Invalid conditions must still throw at the original site, once per attempt.
        Predicate<BlockState> fresh = original.call(selector, next);
        try {
            parsed.put(condition, fresh);
            misses++;
        } catch (Throwable t) {
            Guard.fail(FEATURE, t);
        }
        return fresh;
    }

    private static boolean plain(StateDefinition<?, ?> definition) {
        if (definition == null || definition.getClass() != StateDefinition.class) {
            return false;
        }
        for (Property<?> p : definition.getProperties()) {
            Class<?> type = p.getClass();
            if (type != BooleanProperty.class && type != DirectionProperty.class && type != EnumProperty.class && type != IntegerProperty.class) {
                return false;
            }
        }
        return true;
    }
}
