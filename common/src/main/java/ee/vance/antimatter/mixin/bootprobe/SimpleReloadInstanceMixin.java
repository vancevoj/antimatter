package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.ReloadTrace;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;
import net.minecraft.util.profiling.ProfilerFiller;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Per listener reload timing. Wraps only the barrier and the executors handed to each listener;
 * listener objects, their order and the reload semantics are untouched.
 */
@Mixin(SimpleReloadInstance.class)
public abstract class SimpleReloadInstanceMixin {
    private static final String CREATE = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance$StateFactory;create(Lnet/minecraft/server/packs/resources/PreparableReloadListener$PreparationBarrier;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/server/packs/resources/PreparableReloadListener;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;";

    @Inject(method = "create", at = @At("HEAD"), require = 0)
    private static void antimatter$begin(ResourceManager rm, List<PreparableReloadListener> listeners, Executor bg, Executor game,
                                         CompletableFuture<Unit> waitingFor, boolean profiled, CallbackInfoReturnable<ReloadInstance> cir) {
        try {
            String kind = "server data";
            for (PreparableReloadListener l : listeners) {
                if (l.getClass().getName().startsWith("net.minecraft.client.")) {
                    kind = "client resources";
                    break;
                }
            }
            ReloadTrace.begin(listeners, kind);
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "create", at = @At("RETURN"), require = 0)
    private static void antimatter$attach(ResourceManager rm, List<PreparableReloadListener> listeners, Executor bg, Executor game,
                                          CompletableFuture<Unit> waitingFor, boolean profiled, CallbackInfoReturnable<ReloadInstance> cir) {
        // The two-phase load keeps its own trace (per group); a SplitReload here has no listeners of its own.
        ReloadTrace.attach(cir.getReturnValue() instanceof ee.vance.antimatter.boot.SplitReload ? null : cir.getReturnValue());
    }

    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = CREATE), index = 0, require = 0)
    private PreparableReloadListener.PreparationBarrier antimatter$barrier(PreparableReloadListener.PreparationBarrier b, ResourceManager rm,
                                                                           PreparableReloadListener l, Executor bg, Executor game) {
        return ReloadTrace.barrier(b, l);
    }

    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = CREATE), index = 3, require = 0)
    private Executor antimatter$background(PreparableReloadListener.PreparationBarrier b, ResourceManager rm,
                                           PreparableReloadListener l, Executor bg, Executor game) {
        return ReloadTrace.background(bg, l);
    }

    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = CREATE), index = 4, require = 0)
    private Executor antimatter$game(PreparableReloadListener.PreparationBarrier b, ResourceManager rm,
                                     PreparableReloadListener l, Executor bg, Executor game) {
        return ReloadTrace.game(game, l);
    }

    @ModifyArg(method = "lambda$of$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/PreparableReloadListener;reload(Lnet/minecraft/server/packs/resources/PreparableReloadListener$PreparationBarrier;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/util/profiling/ProfilerFiller;Lnet/minecraft/util/profiling/ProfilerFiller;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"), index = 4, require = 0)
    private static Executor antimatter$listenerBackground(PreparableReloadListener.PreparationBarrier b, ResourceManager rm, ProfilerFiller p1, ProfilerFiller p2,
                                                          Executor bg, Executor game) {
        return ReloadTrace.backgroundFor(b, bg);
    }

    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Ljava/util/List;add(Ljava/lang/Object;)Z"), require = 0)
    private Object antimatter$future(Object f) {
        return f instanceof CompletableFuture<?> cf ? ReloadTrace.future(cf) : f;
    }
}
