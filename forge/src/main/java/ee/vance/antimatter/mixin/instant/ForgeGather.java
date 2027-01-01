package ee.vance.antimatter.mixin.instant;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.early.StartDisplay;
import java.util.concurrent.Executor;
import net.minecraftforge.client.loading.ClientModLoader;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = ClientModLoader.class, remap = false)
abstract class ForgeGather {
    @WrapOperation(method = "lambda$begin$1", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraftforge/fml/ModLoader;gatherAndInitializeMods(Lnet/minecraftforge/fml/ModWorkManager$DrivenExecutor;Ljava/util/concurrent/Executor;Ljava/lang/Runnable;)V"))
    private static void antimatter$gather(@Coerce Object loader, @Coerce Object sync, Executor parallel,
            Runnable draw, Operation<Void> original) {
        StartDisplay.gather(draw, tick -> original.call(loader, sync, parallel, tick));
    }
}
