package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.early.SharedNames;

@Mixin(ResourceLocation.class)
abstract class SharedIds {
    @Shadow @Final @Mutable private String resourceDomain;
    @Shadow @Final @Mutable private String resourcePath;
    @Inject(method="<init>",at=@At("RETURN"))
    private void am$share(CallbackInfo ci) {
        if (!Feature.MEM_IDS.on()) return;
        resourceDomain=SharedNames.keep(resourceDomain);
        resourcePath=SharedNames.keep(resourcePath);
    }
}
