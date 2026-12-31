package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinMarks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Join probe: the nether portal's destination search (and portal creation) before a player changes dimension. */
@Mixin(NetherPortalBlock.class)
public abstract class JoinPortalProbeMixin {
    @Inject(method = "getPortalDestination", at = @At("HEAD"), require = 0)
    private void antimatter$portal(ServerLevel level, Entity e, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
        if (e instanceof Player) {
            JoinMarks.serverBegin("nether portal");
            JoinMarks.mark("server.portalSearch");
        }
    }

    @Inject(method = "getPortalDestination", at = @At("RETURN"), require = 0)
    private void antimatter$found(ServerLevel level, Entity e, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
        if (e instanceof Player) {
            JoinMarks.mark("server.portalSearch.end");
        }
    }
}
