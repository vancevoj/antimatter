package rip.antimatter.mixin.base;

import rip.antimatter.capes.TabStars;
import net.minecraft.client.gui.GuiIngame;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Team;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(GuiIngame.class)
abstract class PlayerList {
    @Redirect(method = "renderGameOverlay", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/scoreboard/ScorePlayerTeam;formatPlayerName(Lnet/minecraft/scoreboard/Team;Ljava/lang/String;)Ljava/lang/String;"))
    private String am$star(Team team, String name) {
        return TabStars.name(name, ScorePlayerTeam.formatPlayerName(team, name));
    }
}
