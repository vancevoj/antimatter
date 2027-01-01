package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.Deferred;
import ee.vance.antimatter.boot.SplitReload;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Where the two-phase load starts: inside vanilla's {@code SimpleReloadInstance.create}, at the {@code of} call that
 * builds the vanilla instance. The listener list here is the one vanilla would start, with every change mods make in
 * create (Fabric API adds every Fabric mod's listener and sorts them, QA F6), and the {@link SplitReload} returned here
 * leaves create the way vanilla's instance would, so every mod's hook on create's return sees the real reload. Only for
 * the game's own resource manager (marked by ReloadableResourceManagerMixin).
 */
@Mixin(SimpleReloadInstance.class)
public abstract class SplitPointMixin {
    @WrapOperation(method = "create", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;of(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;)Lnet/minecraft/server/packs/resources/SimpleReloadInstance;"))
    private static SimpleReloadInstance<Void> antimatter$splitPoint(ResourceManager rm, List<PreparableReloadListener> listeners, Executor bg, Executor game,
                                                                    CompletableFuture<Unit> waitingFor, Operation<SimpleReloadInstance<Void>> original) {
        if (Deferred.mainReload()) {
            Deferred.mainReload(false); // one decision per createReload, also for nested creates
            SplitReload split = Deferred.maybeSplit(rm, listeners, bg, game, waitingFor, false);
            if (split != null) {
                return split;
            }
        }
        return original.call(rm, listeners, bg, game, waitingFor);
    }
}
