package rip.antimatter.mixin.base;

import rip.antimatter.capes.*;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(AbstractClientPlayer.class)
abstract class Capes implements CapeWearer {
    @Unique private CapeMotion am$cloth;
    @Override public CapeMotion antimatter$cape() { return am$cloth; }
    @Override public void antimatter$cape(CapeMotion cloth) { am$cloth = cloth; }

    @Inject(method = "getLocationCape", at = @At("RETURN"), cancellable = true)
    private void am$cape(CallbackInfoReturnable<ResourceLocation> result) {
        AbstractClientPlayer player = (AbstractClientPlayer) (Object) this;
        ResourceLocation cape = PlayerCapes.skin(player.getUniqueID(), result.getReturnValue());
        if (cape != result.getReturnValue()) result.setReturnValue(cape);
    }
}
