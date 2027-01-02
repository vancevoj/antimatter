package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.model.ModelChest;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(ModelChest.class)
abstract class ChestReplay {
    @Inject(method="renderAll",at=@At("HEAD"),cancellable=true)
    private void am$rest(CallbackInfo ci) {
        if (rip.antimatter.gl.StaticChest.draw((ModelChest)(Object)this)) ci.cancel();
    }
}
