package ee.vance.antimatter.mixin.registrylookups;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.sim.RegistryLookups;
import net.minecraft.core.DefaultedMappedRegistry;
import net.minecraft.core.MappedRegistry;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.registries.BaseMappedRegistry;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.HashMap;
import java.util.Map;

@Mixin(value = BaseMappedRegistry.class, remap = false)
public abstract class RegistryAliasMixin {
    @Shadow @Final Map<ResourceLocation, ResourceLocation> aliases;
    @Unique private static final boolean antimatter$plainResolve = RegistryLookups.compatible("alias resolution",
            "net.neoforged.neoforge.registries.BaseMappedRegistry", "resolve",
            "net.minecraft.core.MappedRegistry", "containsKey",
            "net.minecraft.core.DefaultedMappedRegistry", "containsKey",
            "net.minecraft.resources.ResourceLocation", "hashCode",
            "net.minecraft.resources.ResourceLocation", "equals");

    /** A primary lookup follows resolve. With no aliases, the preliminary containsKey has no effect either way. */
    @WrapMethod(method = "resolve(Lnet/minecraft/resources/ResourceLocation;)Lnet/minecraft/resources/ResourceLocation;")
    private ResourceLocation antimatter$resolve(ResourceLocation name, Operation<ResourceLocation> original) {
        Class<?> type = getClass();
        if (antimatter$plainResolve && Feature.SIM_REGISTRY_LOOKUPS.on() && name != null && aliases != null
                && (type == MappedRegistry.class || type == DefaultedMappedRegistry.class)
                && aliases.getClass() == HashMap.class && aliases.isEmpty()) {
            return name;
        }
        return original.call(name);
    }
}
