package ee.vance.antimatter.mixin.bootsplit;

import ee.vance.antimatter.boot.Deferred;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.concurrent.Executor;

/** Every listener of a load gets a barrier here (Fabric has added the listeners of mods by now): a mod's world data may have to wait for the background load too. */
@Mixin(SimpleReloadInstance.class)
abstract class WorldDataWaitMixin {
    @ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance$StateFactory;create(Lnet/minecraft/server/packs/resources/PreparableReloadListener$PreparationBarrier;Lnet/minecraft/server/packs/resources/ResourceManager;Lnet/minecraft/server/packs/resources/PreparableReloadListener;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"), index = 0)
    private PreparableReloadListener.PreparationBarrier antimatter$worldData(PreparableReloadListener.PreparationBarrier b, ResourceManager rm,
                                                                             PreparableReloadListener l, Executor bg, Executor game) {
        return Deferred.worldData(b, l);
    }
}
