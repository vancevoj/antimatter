package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.EntityRenderer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.visual.Room;

@Mixin(EntityRenderer.class)
abstract class SealedCamera {
    @Inject(method="renderWorldPass",at=@At("HEAD"))
    private void am$room(int pass,float partial,long end,CallbackInfo ci) { Room.begin(partial); }

    @Inject(method="renderRainSnow",at=@At("HEAD"),cancellable=true)
    private void am$weather(CallbackInfo ci) { if (Room.hidden()) ci.cancel(); }
}
