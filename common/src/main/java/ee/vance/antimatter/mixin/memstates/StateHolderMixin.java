package ee.vance.antimatter.mixin.memstates;

import com.google.common.collect.Table;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.StateTables;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;

/** Every state gets StateTables' light neighbour table instead of its own ArrayTable (same answers, built on demand). */
@Mixin(StateHolder.class)
public abstract class StateHolderMixin<O, S> {
    @Shadow
    private Table<Property<?>, Comparable<?>, S> neighbours;

    @SuppressWarnings("unchecked")
    @Inject(method = "populateNeighbours", at = @At("HEAD"), cancellable = true)
    private void antimatter$lightNeighbours(Map<Map<Property<?>, Comparable<?>>, S> possibleStateMap, CallbackInfo ci) {
        // A second call keeps vanilla's IllegalStateException; a definition that fails the proof keeps vanilla's tables
        if (this.neighbours != null || !Feature.MEM_STATES.on() || StateTables.OTHERS) {
            return;
        }
        try {
            Table<Property<?>, Comparable<?>, S> t = StateTables.neighbours((StateHolder<?, S>) (Object) this, possibleStateMap);
            if (t != null) {
                this.neighbours = t;
                ci.cancel();
            }
        } catch (Throwable e) {
            Guard.fail(Feature.MEM_STATES, e);
        }
    }
}
