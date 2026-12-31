package ee.vance.antimatter.mixin.joinlogin;

import ee.vance.antimatter.join.QuickLogin;
import net.minecraft.network.Connection;
import net.minecraft.network.TickablePacketListener;
import net.minecraft.server.network.ServerLoginPacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLoginPacketListenerImpl.class)
abstract class LoginMixin {
    @Shadow @Final private Connection connection;

    @Inject(method = "startOfflineClientVerification", at = @At("RETURN"))
    private void antimatter$verify(CallbackInfo ci) {
        if (connection.isMemoryConnection()) QuickLogin.verify((TickablePacketListener) this);
    }
}
