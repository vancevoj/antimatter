package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.RenderGlobal;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.visual.Room;

@Mixin(value=RenderGlobal.class,priority=1100)
abstract class Enclosed {
    @Inject(method={"renderSky","renderClouds"},at=@At("HEAD"),cancellable=true)
    private void am$skip(CallbackInfo ci) {
        if (Room.hidden()) ci.cancel();
    }
    @Inject(method={"markBlockRangeForRenderUpdate","markBlockForUpdate","setWorldAndLoadRenderers"},at=@At("HEAD"))
    private void am$changed(CallbackInfo ci) { Room.reset(); }
}
