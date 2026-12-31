package ee.vance.antimatter.mixin.crowd;

import ee.vance.antimatter.modern.Crowd;
import net.minecraft.client.resources.palette.PalettedTextureManager;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Armor trims are painted and sent to the graphics card when somebody first wears them: any core may look them up, only the game thread makes them. */
@Mixin(PalettedTextureManager.class)
abstract class PalettedCrowdMixin {
    @Shadow @Final @Mutable private Map<Object, PalettedTextureManager.Handle> handles;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$shared(CallbackInfo ci) {
        handles = new ConcurrentHashMap<>();
    }

    @Inject(method = "prepareSlot", at = @At("HEAD"))
    private void antimatter$gameThread(Identifier texture, Identifier palette, CallbackInfoReturnable<PalettedTextureManager.Handle> ci) {
        Crowd.GameThreadOnly.check();
    }
}
