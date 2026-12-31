package ee.vance.antimatter.mixin.registrylookups;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.RegistryLookups;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.Map;
import java.util.Optional;

@Mixin(RegistryAccess.ImmutableRegistryAccess.class)
public abstract class RegistryAccessMixin {
    @Shadow @Final private Map<? extends ResourceKey<? extends Registry<?>>, ? extends Registry<?>> registries;
    @Unique private volatile RegistryLookups antimatter$index;
    @Unique private static final boolean antimatter$plainAccess = RegistryLookups.compatible("registry access",
            "net.minecraft.core.RegistryAccess$ImmutableRegistryAccess", "registry",
            "net.minecraft.resources.ResourceKey", "equals",
            "net.minecraft.resources.ResourceKey", "hashCode");

    @WrapMethod(method = "registry")
    private Optional<Registry<?>> antimatter$registry(ResourceKey<?> key, Operation<Optional<Registry<?>>> original) {
        if (antimatter$plainAccess && Feature.SIM_REGISTRY_LOOKUPS.on() && key != null) {
            try {
                var current = registries;
                RegistryLookups index = antimatter$index;
                if (index == null || !index.matches(current)) {
                    // Concurrent first readers can build equivalent immutable tables. Publish only a complete one.
                    antimatter$index = index = new RegistryLookups(current);
                }
                Optional<Registry<?>> found = index.find(key);
                if (found != null) {
                    return found;
                }
            } catch (Throwable t) {
                Guard.fail(Feature.SIM_REGISTRY_LOOKUPS, t);
            }
        }
        return original.call(key);
    }
}
