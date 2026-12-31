package ee.vance.antimatter.mixin.simbrain;

import ee.vance.antimatter.sim.BrainFlat;
import ee.vance.antimatter.sim.Minds;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.MoveToBlockGoal;
import net.minecraft.world.entity.ai.goal.RemoveBlockGoal;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** sim.brain: a zombie looks for turtle eggs only where a section holds some. */
@Mixin(MoveToBlockGoal.class)
public abstract class TrampleSearchMixin {
    @Shadow @Final protected PathfinderMob mob;
    @Shadow @Final private int searchRange;
    @Shadow @Final private int verticalSearchRange;

    @Inject(method = "findNearestBlock", at = @At("HEAD"), cancellable = true)
    private void am$palettes(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof RemoveBlockGoal goal && BrainFlat.ready()
                && Minds.noneToRemove(goal, this.mob.level(), this.mob.blockPosition(), goal.blockToRemove, this.searchRange, this.verticalSearchRange)) cir.setReturnValue(false);
    }
}
