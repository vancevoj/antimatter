package ee.vance.antimatter.mixin.buildqueue;

import ee.vance.antimatter.modern.OwnChanges;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** chunks.ownChanges: what the player changed is built before the land is drawn (see {@link OwnChanges}). */
@Mixin(LevelRenderer.class)
abstract class OwnChangesMixin {
    @Shadow @Final private LevelRenderState levelRenderState;

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;repositionCamera(Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V", shift = At.Shift.AFTER))
    private void antimatter$own(CallbackInfo ci) {
        OwnChanges.before((LevelRenderer) (Object) this, levelRenderState.sectionUpdateRenderStates);
    }
}
