package ee.vance.antimatter.mixin.dataload;

import ee.vance.antimatter.core.DataLoadWatch;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.server.ReloadableServerResources;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Every server data pack load starts here: the data load check sees its thread and whether a world is live. */
@Mixin(ReloadableServerResources.class)
public abstract class DataLoadCheckMixin {
    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$created(org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        DataLoadWatch.prepared(((ReloadableServerResources) (Object) this).getRecipeManager());
    }

    @Inject(method = "loadResources", at = @At("HEAD"))
    private static void antimatter$check(CallbackInfoReturnable<CompletableFuture<ReloadableServerResources>> cir) {
        try {
            DataLoadWatch.loadStarting();
        } catch (DataLoadWatch.Violation v) {
            throw v; // strict mode: the run fails loudly
        } catch (Throwable t) {
            Guard.fail(Feature.DATA_LOAD_CHECK, t);
        }
    }
}
