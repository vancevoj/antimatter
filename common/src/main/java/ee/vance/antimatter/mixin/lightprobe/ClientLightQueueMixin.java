package ee.vance.antimatter.mixin.lightprobe;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.light.LightStats;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;

/** Time spent applying received light data on the render thread. */
@Mixin(ClientLevel.class)
public abstract class ClientLightQueueMixin {
    @WrapMethod(method = "pollLightUpdates")
    private void antimatter$time(Operation<Void> original) {
        long t0 = System.nanoTime();
        original.call();
        LightStats.pollNs += System.nanoTime() - t0;
    }
}
