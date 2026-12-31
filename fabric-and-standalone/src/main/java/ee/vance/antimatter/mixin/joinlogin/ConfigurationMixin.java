package ee.vance.antimatter.mixin.joinlogin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.join.OwnRegistries;
import ee.vance.antimatter.join.QuickLogin;
import java.util.Queue;
import net.minecraft.network.Connection;
import net.minecraft.network.TickablePacketListener;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.minecraft.server.network.config.SynchronizeRegistriesTask;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerConfigurationPacketListenerImpl.class)
abstract class ConfigurationMixin extends ServerCommonPacketListenerImpl {
    ConfigurationMixin(MinecraftServer server, Connection connection, CommonListenerCookie cookie) {
        super(server, connection, cookie);
    }

    /** The player of this machine takes the server's registries as they are. */
    @WrapOperation(method = "startConfiguration", at = @At(value = "INVOKE", target = "Ljava/util/Queue;add(Ljava/lang/Object;)Z", ordinal = 0))
    private boolean antimatter$registries(Queue<Object> tasks, Object task, Operation<Boolean> original) {
        if (task instanceof SynchronizeRegistriesTask && connection.isMemoryConnection() && server.isSingleplayer() && OwnRegistries.shared()) return true;
        return original.call(tasks, task);
    }

    /**
     * With the registries in front, the next step (the search for a place to spawn, which loads chunks) begins on the server's thread, when the client has
     * answered. Without them it is the first step and would begin here, on the network's thread: then the server's thread takes the chunk's ticket away under it,
     * and a player who is new in this world is turned away ("No chunk was scheduled for loading").
     */
    @WrapOperation(method = "returnToWorld", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/network/ServerConfigurationPacketListenerImpl;startNextTask()V"))
    private void antimatter$onServer(ServerConfigurationPacketListenerImpl self, Operation<Void> original) {
        if (!connection.isMemoryConnection() || server.isSameThread()) original.call(self);
        else server.execute(() -> {
            if (isAcceptingMessages()) original.call(self);
        });
    }

    @Inject(method = "startConfiguration", at = @At("RETURN"))
    private void antimatter$begin(CallbackInfo ci) {
        if (connection.isMemoryConnection()) QuickLogin.configure((TickablePacketListener) this);
    }

    @Inject(method = "handleConfigurationFinished", at = @At("RETURN"))
    private void antimatter$end(CallbackInfo ci) {
        QuickLogin.entered();
    }
}
