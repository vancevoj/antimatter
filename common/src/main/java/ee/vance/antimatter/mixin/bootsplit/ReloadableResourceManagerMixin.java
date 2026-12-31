package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.Deferred;
import ee.vance.antimatter.boot.SplitReload;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * The game's own client resource reloads: vanilla's {@code SimpleReloadInstance.create} runs as always, and the two-phase
 * load starts inside it ({@link SplitPointMixin}); create runs exactly once with every mod's hooks on it.
 */
@Mixin(ReloadableResourceManager.class)
public abstract class ReloadableResourceManagerMixin {
    @Shadow
    @Final
    private PackType type;

    @WrapOperation(method = "createReload", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;"))
    private ReloadInstance antimatter$split(ResourceManager rm, List<PreparableReloadListener> listeners, Executor bg, Executor game,
                                           CompletableFuture<Unit> waitingFor, boolean profiled, Operation<ReloadInstance> original) {
        // Only the game's own resource manager: mods may make private client managers of their own.
        boolean main = this.type == PackType.CLIENT_RESOURCES && (Object) this == Minecraft.getInstance().getResourceManager();
        ReloadInstance r;
        Deferred.mainReload(main);
        try {
            r = original.call(rm, listeners, bg, game, waitingFor, profiled);
        } finally {
            Deferred.mainReload(false);
        }
        if (main && !(r instanceof SplitReload)) {
            Deferred.onVanillaReload(r);
        }
        return r;
    }
}
