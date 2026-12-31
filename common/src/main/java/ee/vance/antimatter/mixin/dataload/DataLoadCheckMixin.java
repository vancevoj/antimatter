package ee.vance.antimatter.mixin.dataload;

import ee.vance.antimatter.core.DataLoadWatch;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.commands.Commands;
import net.minecraft.core.LayeredRegistryAccess;
import net.minecraft.server.RegistryLayer;
import net.minecraft.server.ReloadableServerResources;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.flag.FeatureFlagSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Every server data pack load starts here: the data load check sees its thread and whether a world is live. */
@Mixin(ReloadableServerResources.class)
public abstract class DataLoadCheckMixin {
    @Inject(method = "loadResources", at = @At("HEAD"))
    private static void antimatter$check(ResourceManager resources, LayeredRegistryAccess<RegistryLayer> registries, FeatureFlagSet features,
                                         Commands.CommandSelection selection, int functionLevel, Executor bg, Executor game,
                                         CallbackInfoReturnable<CompletableFuture<ReloadableServerResources>> cir) {
        try {
            DataLoadWatch.loadStarting();
        } catch (DataLoadWatch.Violation v) {
            throw v; // strict mode: the run fails loudly
        } catch (Throwable t) {
            Guard.fail(Feature.DATA_LOAD_CHECK, t);
        }
    }
}
