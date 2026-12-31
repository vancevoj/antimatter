package ee.vance.antimatter.mixin.simbrain;

import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.GoalSelector;
import net.minecraft.world.entity.ai.goal.WrappedGoal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.EnumSet;

/** sim.brain: with no control taken away from a mob (nearly always) none of its goals can hold one that is. */
@Mixin(GoalSelector.class)
public abstract class GoalFlagsMixin {
    @Inject(method = "goalContainsAnyFlags", at = @At("HEAD"), cancellable = true)
    private static void am$none(WrappedGoal goal, EnumSet<Goal.Flag> disabled, CallbackInfoReturnable<Boolean> cir) {
        if (disabled.isEmpty()) cir.setReturnValue(false);
    }
}
