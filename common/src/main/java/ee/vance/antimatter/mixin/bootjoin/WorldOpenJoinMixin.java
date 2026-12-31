package ee.vance.antimatter.mixin.bootjoin;

import ee.vance.antimatter.boot.JoinGate;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A world is opened from the list (its data packs load first): the "still loading" line shows from the click on. */
@Mixin(WorldOpenFlows.class)
public abstract class WorldOpenJoinMixin {
    @Inject(method = "openWorld", at = @At("HEAD"), require = 0)
    private void antimatter$open(String levelId, Runnable onFail, CallbackInfo ci) {
        JoinGate.joinStarted("singleplayer " + levelId);
    }
}
