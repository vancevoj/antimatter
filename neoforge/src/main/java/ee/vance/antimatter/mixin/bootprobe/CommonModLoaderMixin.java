package ee.vance.antimatter.mixin.bootprobe;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.BootClock;
import net.neoforged.neoforge.internal.CommonModLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.concurrent.Executor;
import java.util.function.BiFunction;

/** Loader phase marks: mod construction, registries, configs, setup events, IMC, load complete. */
@Mixin(CommonModLoader.class)
public abstract class CommonModLoaderMixin {
    @WrapOperation(method = "begin", at = @At(value = "INVOKE", target = "Lnet/neoforged/fml/ModLoader;gatherAndInitializeMods(Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/lang/Runnable;)V"), require = 0)
    private static void antimatter$construct(Executor sync, Executor parallel, Runnable periodic, Operation<Void> op) {
        BootClock.mark("mods.construct");
        op.call(sync, parallel, periodic);
        BootClock.mark("mods.construct.end");
    }

    @WrapOperation(method = {"begin", "load", "finish"}, at = @At(value = "INVOKE", target = "Lnet/neoforged/fml/ModLoader;runInitTask(Ljava/lang/String;Ljava/util/concurrent/Executor;Ljava/lang/Runnable;Ljava/lang/Runnable;)V"), require = 0)
    private static void antimatter$task(String name, Executor sync, Runnable periodic, Runnable task, Operation<Void> op) {
        String key = key(name);
        BootClock.mark(key);
        op.call(name, sync, periodic, task);
        BootClock.mark(key + ".end");
    }

    @WrapOperation(method = {"load", "finish"}, at = @At(value = "INVOKE", target = "Lnet/neoforged/fml/ModLoader;dispatchParallelEvent(Ljava/lang/String;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/lang/Runnable;Ljava/util/function/BiFunction;)V"), require = 0)
    private static void antimatter$event(String name, Executor sync, Executor parallel, Runnable periodic, BiFunction<?, ?, ?> gen, Operation<Void> op) {
        String key = key(name);
        BootClock.mark(key);
        op.call(name, sync, parallel, periodic, gen);
        BootClock.mark(key + ".end");
    }

    private static String key(String name) {
        String n = name.toLowerCase();
        if (n.startsWith("complete loading")) {
            return "mods.complete";
        }
        return "mods." + n.replace(' ', '_');
    }
}
