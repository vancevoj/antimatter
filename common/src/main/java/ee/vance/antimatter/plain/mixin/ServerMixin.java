package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.plain.PlainHooks;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftServer.class)
abstract class ServerMixin {
    @Unique
    private MinecraftServer antimatter$self() {
        return (MinecraftServer) (Object) this;
    }

    @Inject(method = "runServer", at = @At("HEAD"))
    private void antimatter$about(CallbackInfo ci) {
        ServerLifecycleHooks.current = antimatter$self();
        PlainHooks.post(new ServerAboutToStartEvent(antimatter$self()));
    }

    @Inject(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;loadStatusIcon()Ljava/util/Optional;"))
    private void antimatter$started(CallbackInfo ci) {
        PlainHooks.post(new ServerStartingEvent(antimatter$self()));
        PlainHooks.post(new ServerStartedEvent(antimatter$self()));
    }

    @Inject(method = "tickServer", at = @At("HEAD"))
    private void antimatter$tick(BooleanSupplier time, CallbackInfo ci) {
        PlainHooks.post(new ServerTickEvent.Pre(time, antimatter$self()));
    }

    @Inject(method = "tickServer", at = @At("RETURN"))
    private void antimatter$ticked(BooleanSupplier time, CallbackInfo ci) {
        PlainHooks.post(new ServerTickEvent.Post(time, antimatter$self()));
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void antimatter$stopping(CallbackInfo ci) {
        PlainHooks.post(new ServerStoppingEvent(antimatter$self()));
    }

    @Inject(method = "stopServer", at = @At("RETURN"))
    private void antimatter$stopped(CallbackInfo ci) {
        PlainHooks.post(new ServerStoppedEvent(antimatter$self()));
        ServerLifecycleHooks.current = null;
    }
}
