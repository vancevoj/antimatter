package ee.vance.antimatter.mixin.bootsplit;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.FirstLoad;
import net.minecraft.client.Minecraft;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;
import net.minecraft.util.Unit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/** Where the two-part load begins: inside create, where the list of listeners is the one the game would start with. */
@Mixin(SimpleReloadInstance.class)
abstract class SplitPointMixin {
    @WrapOperation(method = "create", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/packs/resources/SimpleReloadInstance;of(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;)Lnet/minecraft/server/packs/resources/ReloadInstance;"))
    private static ReloadInstance antimatter$split(ResourceManager manager, List<PreparableReloadListener> listeners, Executor threads, Executor game, CompletableFuture<Unit> before, Operation<ReloadInstance> own) {
        Minecraft mc = game instanceof Minecraft m ? m : null;   // the client's own resources, not a server's data
        if (mc == null || !(mc.getResourceManager() instanceof ReloadableResourceManager r) || r.resources != manager) return own.call(manager, listeners, threads, game, before);
        ReloadInstance i = FirstLoad.instance(manager, listeners, before);
        if (i == null) i = own.call(manager, listeners, threads, game, before);
        FirstLoad.began(i);
        return i;
    }
}
