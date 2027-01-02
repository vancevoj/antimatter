package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.util.registry.RegistryNamespaced;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(RegistryNamespaced.class)
abstract class RegistryKeys {
    @Unique private volatile Object[] am$lastName;
    @Inject(method="register",at=@At("HEAD"))
    private void am$invalidate(CallbackInfo ci) { am$lastName=null; }
    @Inject(method="getNameForObject",at=@At("HEAD"),cancellable=true)
    private void am$name(Object key,CallbackInfoReturnable<Object> ci) {
        Object[] pair=am$lastName;
        if (Feature.SIM_REGISTRY_LOOKUPS.on() && pair!=null && pair[0]==key) ci.setReturnValue(pair[1]);
    }
    @Inject(method="getNameForObject",at=@At("RETURN"))
    private void am$record(Object key,CallbackInfoReturnable<Object> ci) {
        if (Feature.SIM_REGISTRY_LOOKUPS.on() && ci.getReturnValue()!=null) am$lastName=new Object[]{key,ci.getReturnValue()};
    }
}
