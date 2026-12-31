package ee.vance.antimatter.mixin.joinlogin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.join.QuickLogin;
import java.util.concurrent.locks.LockSupport;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(MinecraftServer.class)
abstract class ServerWaitMixin {
    @Shadow private boolean waitingForNextTick;

    @WrapMethod(method = "waitForTasks")
    private void antimatter$entering(Operation<Void> original) {
        if (waitingForNextTick && QuickLogin.step((MinecraftServer) (Object) this)) LockSupport.parkNanos("a player is on the way in", 200_000);
        else original.call();
    }
}
