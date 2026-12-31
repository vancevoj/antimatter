package ee.vance.antimatter.mixin.simrest;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.sim.TickRest;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.world.ticks.LevelChunkTicks;
import net.minecraft.world.ticks.LevelTicks;
import net.minecraft.world.ticks.ScheduledTick;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.LongPredicate;

/** sim.tickRest: a chunk that is due but beyond the simulation distance keeps its place in the table with the time "never". */
@Mixin(LevelTicks.class)
public abstract class LevelTicksRestMixin<T> implements TickRest.Table {
    @Shadow @Final private Long2ObjectMap<LevelChunkTicks<T>> allContainers;
    @Shadow @Final private Long2LongMap nextTickForContainer;
    @Unique private LongPredicate am$simulated;

    @Override
    public void am$simulated(LongPredicate simulated) {
        this.am$simulated = simulated;
    }

    // Writing the value of a key that is there does not disturb the walk over the table, and its order stays.
    @WrapOperation(method = "sortContainersToTick", at = @At(value = "INVOKE", target = "Ljava/util/function/LongPredicate;test(J)Z", remap = false))
    private boolean am$due(LongPredicate check, long chunk, Operation<Boolean> original) {
        boolean ticks = original.call(check, chunk);
        if (!ticks && this.am$simulated != null && Feature.SIM_TICK_REST.on() && !this.am$simulated.test(chunk)) {
            this.nextTickForContainer.put(chunk, Long.MAX_VALUE);
            TickRest.rested++;
        }
        return ticks;
    }

    @Override
    public void am$wake(long chunk) {
        if (this.nextTickForContainer.get(chunk) != Long.MAX_VALUE || !this.nextTickForContainer.containsKey(chunk)) return;
        LevelChunkTicks<T> ticks = this.allContainers.get(chunk);
        ScheduledTick<T> next = ticks == null ? null : ticks.peek();
        // without a tick the game's own walk drops the entry as soon as it is due
        this.nextTickForContainer.put(chunk, next == null ? Long.MIN_VALUE : next.triggerTick());
        TickRest.woken++;
    }
}
