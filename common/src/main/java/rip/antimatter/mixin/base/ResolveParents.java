package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.ModelBlock;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(ModelBlock.class)
abstract class ResolveParents {
    @Unique private boolean am$resolved;
    @Inject(method="getParentFromMap",at=@At("HEAD"))
    private void am$parent(CallbackInfo ci) { am$resolved=false; }

    @Inject(method="isResolved",at=@At("HEAD"),cancellable=true)
    private void am$reuse(CallbackInfoReturnable<Boolean> ci) {
        if (Feature.BOOT_RESOLVE_ONCE.on() && am$resolved) ci.setReturnValue(true);
    }
    @Inject(method="isResolved",at=@At("RETURN"))
    private void am$checked(CallbackInfoReturnable<Boolean> ci) {
        if (Feature.BOOT_RESOLVE_ONCE.on() && ci.getReturnValue()) am$resolved=true;
    }
}
