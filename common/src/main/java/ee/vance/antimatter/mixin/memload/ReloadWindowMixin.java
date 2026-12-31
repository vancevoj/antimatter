package ee.vance.antimatter.mixin.memload;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.memory.LoadWindow;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Resource and data pack reloads (client and server) are loading windows for identifier paths. */
@Mixin(SimpleReloadInstance.class)
public abstract class ReloadWindowMixin {
    @Inject(method = "create", at = @At("HEAD"))
    private static void antimatter$open(ResourceManager rm, List<PreparableReloadListener> listeners, Executor bg, Executor game,
                                        CompletableFuture<Unit> waitingFor, boolean profiled, CallbackInfoReturnable<ReloadInstance> cir) {
        if (Feature.MEM_IDS.on() || Feature.MEM_SHAPES.on()) {
            LoadWindow.openLoading();
        }
    }

    @Inject(method = "create", at = @At("RETURN"))
    private static void antimatter$closeWhenDone(ResourceManager rm, List<PreparableReloadListener> listeners, Executor bg, Executor game,
                                                 CompletableFuture<Unit> waitingFor, boolean profiled, CallbackInfoReturnable<ReloadInstance> cir) {
        if (Feature.MEM_IDS.on() || Feature.MEM_SHAPES.on()) {
            ReloadInstance instance = cir.getReturnValue();
            if (instance == null) {
                // No reload started (the two-phase load reads the listener list through create in capture mode):
                // close the window opened at HEAD at once.
                LoadWindow.closeLoading();
                return;
            }
            instance.done().whenComplete((r, t) -> LoadWindow.closeLoading());
        }
    }
}
