package ee.vance.antimatter.mixin.joinlogin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.join.OwnRegistries;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientCommonPacketListenerImpl;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.client.multiplayer.CommonListenerCookie;
import net.minecraft.client.multiplayer.RegistryDataCollector;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** The server of this game sent no registries: they are shared (join/OwnRegistries). */
@Mixin(ClientConfigurationPacketListenerImpl.class)
abstract class ClientRegistriesMixin extends ClientCommonPacketListenerImpl {
    @Shadow @Final private RegistryDataCollector registryDataCollector;

    ClientRegistriesMixin(Minecraft minecraft, Connection connection, CommonListenerCookie cookie) {
        super(minecraft, connection, cookie);
    }

    @WrapOperation(method = "handleConfigurationFinished", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientConfigurationPacketListenerImpl;runWithResources(Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Object antimatter$shared(ClientConfigurationPacketListenerImpl self, Function<?, ?> load, Operation<Object> original) {
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server != null && connection.isMemoryConnection() && registryDataCollector.contentsCollector == null) return OwnRegistries.of(server.registryAccess());
        return original.call(self, load);
    }
}
