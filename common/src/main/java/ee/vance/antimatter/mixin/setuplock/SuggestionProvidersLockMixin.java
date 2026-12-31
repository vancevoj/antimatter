package ee.vance.antimatter.mixin.setuplock;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.SetupLock;
import net.minecraft.commands.synchronization.SuggestionProviders;
import org.spongepowered.asm.mixin.Mixin;

/** One write at a time into {@code SuggestionProviders}'s shared map from NeoForge's parallel loading steps (see SetupLock). */
@Mixin(SuggestionProviders.class)
public abstract class SuggestionProvidersLockMixin {
    @WrapMethod(method = "register(Lnet/minecraft/resources/ResourceLocation;Lcom/mojang/brigadier/suggestion/SuggestionProvider;)Lcom/mojang/brigadier/suggestion/SuggestionProvider;", require = 0)
    private static com.mojang.brigadier.suggestion.SuggestionProvider<?> antimatter$lock(net.minecraft.resources.ResourceLocation name, com.mojang.brigadier.suggestion.SuggestionProvider<?> provider, Operation<com.mojang.brigadier.suggestion.SuggestionProvider<?>> original) {
        boolean held = SetupLock.enter(SetupLock.Site.SUGGESTION_PROVIDERS);
        try {
            return original.call(name, provider);
        } finally {
            if (held) {
                SetupLock.exit();
            }
        }
    }
}
