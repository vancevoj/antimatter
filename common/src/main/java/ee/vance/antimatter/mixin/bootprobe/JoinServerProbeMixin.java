package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinMarks;
import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Join probe: the server side of joining and respawning. */
@Mixin(PlayerList.class)
public abstract class JoinServerProbeMixin {
    @Inject(method = "placeNewPlayer", at = @At("HEAD"), require = 0)
    private void antimatter$place(Connection c, ServerPlayer p, CommonListenerCookie cookie, CallbackInfo ci) {
        JoinMarks.mark("server.placePlayer");
    }

    @Inject(method = "placeNewPlayer", at = @At("RETURN"), require = 0)
    private void antimatter$placed(Connection c, ServerPlayer p, CommonListenerCookie cookie, CallbackInfo ci) {
        JoinMarks.mark("server.placePlayer.end");
    }

    @Inject(method = "respawn", at = @At("HEAD"), require = 0)
    private void antimatter$respawn(ServerPlayer p, boolean keep, Entity.RemovalReason r, CallbackInfoReturnable<ServerPlayer> cir) {
        JoinMarks.serverBegin("respawn");
        JoinMarks.mark("server.respawn");
    }

    @Inject(method = "respawn", at = @At("RETURN"), require = 0)
    private void antimatter$respawned(ServerPlayer p, boolean keep, Entity.RemovalReason r, CallbackInfoReturnable<ServerPlayer> cir) {
        JoinMarks.mark("server.respawn.end");
    }
}
