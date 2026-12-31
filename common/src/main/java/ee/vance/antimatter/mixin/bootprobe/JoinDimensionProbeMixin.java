package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinMarks;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Join probe: a player changing dimension (portal, command). */
@Mixin(ServerPlayer.class)
public abstract class JoinDimensionProbeMixin {
    @Inject(method = "changeDimension", at = @At("HEAD"), require = 0)
    private void antimatter$change(DimensionTransition t, CallbackInfoReturnable<Entity> cir) {
        JoinMarks.serverBegin("dimension change");
        JoinMarks.mark("server.changeDimension");
    }

    @Inject(method = "changeDimension", at = @At("RETURN"), require = 0)
    private void antimatter$changed(DimensionTransition t, CallbackInfoReturnable<Entity> cir) {
        JoinMarks.mark("server.changeDimension.end");
    }
}
