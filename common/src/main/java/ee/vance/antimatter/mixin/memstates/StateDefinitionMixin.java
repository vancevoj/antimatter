package ee.vance.antimatter.mixin.memstates;

import com.google.common.collect.ImmutableList;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.memory.StateShare;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.StateHolder;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A finished definition's states share equal property map arrays (StateShare). */
@Mixin(StateDefinition.class)
public abstract class StateDefinitionMixin<O, S extends StateHolder<O, S>> {
    @Shadow
    @Final
    private ImmutableList<S> states;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$shareValues(CallbackInfo ci) {
        if (!Feature.MEM_STATES.on()) {
            return;
        }
        try {
            for (S s : this.states) {
                StateShare.values(s.getValues());
            }
        } catch (Throwable t) {
            Guard.fail(Feature.MEM_STATES, t);
        }
    }
}
