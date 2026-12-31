package ee.vance.antimatter.sim;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/** One immutable registry set, including the wrappers returned by registry(). Never cache entries within a registry. */
public final class RegistryLookups {
    private final Map<?, ?> source;
    private final IdentityHashMap<ResourceKey<?>, Optional<Registry<?>>> byKey;

    public RegistryLookups(Map<? extends ResourceKey<?>, ? extends Registry<?>> registries) {
        source = registries;
        // ImmutableRegistryAccess builds the table with Map.copyOf or Guava's toImmutableMap collector.
        Class<?> type = registries.getClass();
        if (type == Map.of().getClass() || type == Map.of(0, 0).getClass()
                || type.getName().equals("com.google.common.collect.RegularImmutableMap")) {
            byKey = new IdentityHashMap<>(registries.size());
            registries.forEach((key, registry) -> byKey.put(key, Optional.of(registry)));
        } else {
            byKey = null;
        }
    }

    public boolean matches(Map<?, ?> live) {
        return source == live;
    }

    /** Null requests Minecraft's own handling for absent keys and unknown maps. */
    public Optional<Registry<?>> find(ResourceKey<?> key) {
        return byKey == null ? null : byKey.get(key);
    }

    public static boolean compatible(String path, String... methods) {
        try {
            for (int i = 0; i < methods.length; i += 2) {
                String hook = ForeignPatches.touching(methods[i], methods[i + 1]);
                if (hook != null) {
                    Log.info("Registry lookups: original " + path + " due to " + hook);
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_REGISTRY_LOOKUPS, t);
            return false;
        }
    }
}
