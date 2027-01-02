package rip.antimatter.mixin.base;

import com.google.common.util.concurrent.Futures;
import rip.antimatter.core.Feature;
import net.minecraft.server.integrated.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** A disconnect can finish the integrated world's last tick between scheduling and waiting for the logout.
 * That task can never be run. Do not cancel a task, stop the thread or skip saving. */
@Mixin(IntegratedServer.class)
abstract class LeaveWorld {
    @Redirect(method = "initiateShutdown", at = @At(value = "INVOKE", remap = false,
            target = "Lcom/google/common/util/concurrent/Futures;getUnchecked(Ljava/util/concurrent/Future;)Ljava/lang/Object;"))
    private Object am$leave(Future<?> logout) {
        if (!Feature.QUIT_UNLOAD.on()) return Futures.getUnchecked(logout);
        IntegratedServer local = (IntegratedServer) (Object) this;
        boolean interrupted = false;
        try {
            while (!logout.isDone()) {
                if (local.isServerStopped()) return null;
                try { return logout.get(50, TimeUnit.MILLISECONDS); }
                catch (TimeoutException checkAgain) { }
                catch (InterruptedException retry) { interrupted = true; }
                catch (ExecutionException failure) { break; }
            }
            return Futures.getUnchecked(logout);
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }
}
