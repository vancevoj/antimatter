package ee.vance.antimatter.mixin.textorder;

import net.minecraft.world.scores.Scoreboard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts every change of scores, objectives and teams. */
@Mixin(Scoreboard.class)
abstract class ScoreboardVersionMixin {
    @Inject(method = {"onObjectiveAdded", "onObjectiveChanged", "onObjectiveRemoved", "onScoreChanged", "onScoreLockChanged", "onPlayerRemoved", "onPlayerScoreRemoved", "onTeamAdded", "onTeamChanged", "onTeamRemoved", "loadPlayerScore",
            "removePlayerFromTeam(Ljava/lang/String;Lnet/minecraft/world/scores/PlayerTeam;)V"}, at = @At("HEAD"))
    private void antimatter$changed(CallbackInfo ci) {
        ((Scoreboard) (Object) this).antimatter$version++;
    }

    @Inject(method = {"addPlayerToTeam", "getOrCreatePlayerScore(Lnet/minecraft/world/scores/ScoreHolder;Lnet/minecraft/world/scores/Objective;Z)Lnet/minecraft/world/scores/ScoreAccess;"}, at = @At("HEAD"))
    private void antimatter$changing(CallbackInfoReturnable<?> cir) {
        ((Scoreboard) (Object) this).antimatter$version++;
    }
}
