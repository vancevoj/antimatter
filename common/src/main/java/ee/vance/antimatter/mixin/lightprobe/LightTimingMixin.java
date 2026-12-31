package ee.vance.antimatter.mixin.lightprobe;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.light.LightStats;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;

/** Light propagation time per run, client (render thread) and integrated server (light worker). */
@Mixin(LevelLightEngine.class)
public abstract class LightTimingMixin {
    @WrapMethod(method = "runLightUpdates")
    private int antimatter$time(Operation<Integer> original) {
        long t0 = System.nanoTime();
        int n = original.call();
        LightStats.ran(System.nanoTime() - t0, n);
        return n;
    }
}
