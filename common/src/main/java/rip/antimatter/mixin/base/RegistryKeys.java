package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.util.RegistryNamespaced;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(RegistryNamespaced.class)
abstract class RegistryKeys {
    @Unique private volatile Object[] am$lastName;
    @Inject(method="addObject",at=@At("HEAD"))
    private void am$invalidate(CallbackInfo ci) { am$lastName=null; }
    @Inject(method="getNameForObject",at=@At("HEAD"),cancellable=true)
    private void am$name(Object key,CallbackInfoReturnable<String> ci) {
        Object[] pair=am$lastName;
        if (Feature.SIM_REGISTRY_LOOKUPS.on() && pair!=null && pair[0]==key) ci.setReturnValue((String)pair[1]);
    }
    @Inject(method="getNameForObject",at=@At("RETURN"))
    private void am$record(Object key,CallbackInfoReturnable<String> ci) {
        if (Feature.SIM_REGISTRY_LOOKUPS.on() && ci.getReturnValue()!=null) am$lastName=new Object[]{key,ci.getReturnValue()};
    }
}
