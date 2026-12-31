package ee.vance.antimatter.platform;

import ee.vance.antimatter.core.Log;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Every list of patches of every mod. Mixin takes a list out of {@code Mixins.getConfigs()} as soon as it has opened it,
 * and opens them in the order of the mods: asked there alone, the mods that come before Antimatter are missing
 * (on NeoForge all of them).
 */
final class PatchLists {
    private PatchLists() {
    }

    static Set<IMixinConfig> all() {
        Set<IMixinConfig> out = new LinkedHashSet<>();
        for (var c : Mixins.getConfigs()) if (c.getConfig() != null) out.add(c.getConfig());
        try {
            Object processor = processor(MixinEnvironment.getCurrentEnvironment().getActiveTransformer(), 4);
            for (String name : new String[]{"pendingConfigs", "configs"}) {
                if (field(processor, name) instanceof Collection<?> l) for (Object o : l) if (o instanceof IMixinConfig c) out.add(c);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            Log.warn("Patches of mods that were loaded before Antimatter cannot be seen: " + e);
        }
        return out;
    }

    /** Mixin's own worker; a library mod (LibJF) may have put a transformer of its own in front of Mixin's. */
    private static Object processor(Object transformer, int deep) throws ReflectiveOperationException {
        try {
            return field(transformer, "processor");
        } catch (NoSuchFieldException wrapped) {
            for (Class<?> c = transformer.getClass(); c != null && deep > 0; c = c.getSuperclass()) {
                for (var f : c.getDeclaredFields()) {
                    if (f.getType().isPrimitive()) continue;
                    f.setAccessible(true);
                    if (f.get(transformer) instanceof IMixinTransformer inner && inner != transformer) return processor(inner, deep - 1);
                }
            }
            throw wrapped;
        }
    }

    /** The names of the patches in a list, for both sides and for the client; empty when this Mixin keeps them another way. */
    static List<String> names(IMixinConfig config) {
        List<String> out = new ArrayList<>();
        String in = config.getMixinPackage();
        if (in == null) return out;
        if (!in.endsWith(".")) in += ".";
        for (String kind : new String[]{"mixinClasses", "mixinClassesClient"}) {
            try {
                if (field(config, kind) instanceof List<?> l) for (Object o : l) out.add(in + o);
            } catch (ReflectiveOperationException | RuntimeException otherLibraryVersion) {
                // this list cannot be read: its patches are not counted
            }
        }
        return out;
    }

    /** The mod a list belongs to, as the loader noted it. */
    static String mod(IMixinConfig config) {
        return config.hasDecoration("fabric-modId") ? String.valueOf(config.<Object>getDecoration("fabric-modId")) : config.getMixinPackage();
    }

    private static Object field(Object owner, String name) throws ReflectiveOperationException {
        for (Class<?> c = owner.getClass(); c != null; c = c.getSuperclass()) {
            try {
                var f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(owner);
            } catch (NoSuchFieldException up) {
                // in a class above
            }
        }
        throw new NoSuchFieldException(name + " in " + owner.getClass().getName());
    }
}
