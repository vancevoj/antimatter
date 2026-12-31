package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.boot.BootClock;
import net.minecraft.server.WorldLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

/** Data pack loads (registries, tags, recipes, advancements, loot) for world screens and world loads. */
@Mixin(WorldLoader.class)
public abstract class WorldLoaderMixin {
    private static final AtomicInteger antimatter$count = new AtomicInteger();

    @Inject(method = "load", at = @At("HEAD"), require = 0)
    private static void antimatter$begin(WorldLoader.InitConfig config, WorldLoader.WorldDataSupplier<?> supplier, WorldLoader.ResultFactory<?, ?> factory,
                                         Executor bg, Executor sync, CallbackInfoReturnable<CompletableFuture<?>> cir) {
        BootClock.world("datapacks#" + (antimatter$count.get() + 1));
    }

    @Inject(method = "load", at = @At("RETURN"), require = 0)
    private static void antimatter$load(WorldLoader.InitConfig config, WorldLoader.WorldDataSupplier<?> supplier, WorldLoader.ResultFactory<?, ?> factory,
                                        Executor bg, Executor sync, CallbackInfoReturnable<CompletableFuture<?>> cir) {
        int n = antimatter$count.incrementAndGet();
        BootClock.world("datapacks#" + n + ".sync");
        CompletableFuture<?> f = cir.getReturnValue();
        if (f != null) {
            f.whenComplete((r, t) -> BootClock.world("datapacks#" + n + ".end"));
        }
    }
}
