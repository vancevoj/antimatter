package ee.vance.antimatter.mixin.replay;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.replay.Site;
import ee.vance.antimatter.replay.Taint;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.entity.player.Player;

/** Sentinel: spyglass use (sign outlines are visible while scoping). */
@Mixin(Player.class)
public abstract class TaintPlayerMixin {
    @ModifyReturnValue(require = 0, method = "isScoping", at = @At("RETURN"))
    private boolean antimatter$playerscoping(boolean v) {
        if (Taint.on) {
            Taint.read(Site.PLAYER_SCOPING, (Object) this, null, v);
        }
        return v;
    }
}
