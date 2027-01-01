package ee.vance.antimatter.memory;

import com.mojang.math.Transformation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.block.model.Variant;
import net.minecraft.client.resources.model.BlockModelRotation;
import net.minecraft.resources.ResourceLocation;

import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * LazyModels visits pure models in increasing order before invoking any custom bakers. The first
 * occurrence of an immutable Variant supplies its bake key to putIfAbsent. Repeats of that same
 * object cannot become an earlier owner. Different variants still compete by the actual key.
 */
final class ModelKeys {
    private final IdentityHashMap<Object, Boolean> seen;
    static volatile java.util.function.BiPredicate<Map<Object, Integer>, Object> verifyKey;
    private boolean active = true;
    private int repeats;

    ModelKeys(IdentityHashMap<Object, Boolean> scratch, List<Transformation> rotations) {
        scratch.clear();
        seen = scratch;
        // Custom transformations may hold a matrix their creator can still change.
        for (Transformation rotation : rotations) {
            seen.put(rotation, Boolean.FALSE);
        }
    }

    static ModelKeys start(IdentityHashMap<Object, Boolean> scratch, Class<?> key) {
        if (!Feature.BOOT_MODEL_KEYS.on()) {
            return null;
        }
        try {
            var bakery = ForeignPatches.registered(key.getEnclosingClass().getName());
            if (bakery.stream().noneMatch(m -> m.getClassName().equals("ee.vance.antimatter.mixin.memlazy.ModelBakeryLazyMixin"))) {
                Guard.disable(Feature.BOOT_MODEL_KEYS, "bakery hook metadata unavailable");
                return null;
            }
            for (Class<?> type : List.of(key, Variant.class, Transformation.class, BlockModelRotation.class, ResourceLocation.class)) {
                for (var mixin : ForeignPatches.registered(type.getName())) {
                    if (!mixin.getClassName().startsWith("ee.vance.antimatter.mixin.")) {
                        Guard.disable(Feature.BOOT_MODEL_KEYS, "other mixin on " + type.getName() + " (" + mixin.getClassName() + ")");
                        return null;
                    }
                }
            }
            return new ModelKeys(scratch, Arrays.stream(BlockModelRotation.values()).map(BlockModelRotation::getRotation).toList());
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_MODEL_KEYS, t);
            return null;
        }
    }

    boolean indexed(Variant variant, Constructor<?> key, Map<Object, Integer> owners) {
        if (!active || variant == null || variant.getClass() != Variant.class) {
            return false;
        }
        try {
            if (!seen.containsKey(variant.getRotation()) || seen.put(variant, Boolean.TRUE) == null) {
                return false;
            }
            var verify = verifyKey;
            if (verify != null && !verify.test(owners, key.newInstance(variant.getModelLocation(), variant.getRotation(), variant.isUvLocked()))) {
                active = false;
                Guard.disable(Feature.BOOT_MODEL_KEYS, "missing bake key for a repeated variant");
                return false;
            }
            repeats++;
            return true;
        } catch (Throwable t) {
            active = false;
            Guard.fail(Feature.BOOT_MODEL_KEYS, t);
            return false;
        }
    }

    void report() {
        try {
            Log.info("Model keys: " + repeats + " repeated variants" + (verifyKey == null ? "" : " (verification enabled)"));
        } catch (Throwable t) {
            Guard.fail(Feature.BOOT_MODEL_KEYS, t);
        }
    }
}
