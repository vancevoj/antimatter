package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.util.ResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.early.SharedNames;

@Mixin(ResourceLocation.class)
abstract class SharedIds {
    @Shadow @Final @Mutable protected String namespace;
    @Shadow @Final @Mutable protected String path;
    @Inject(method="<init>(I[Ljava/lang/String;)V",at=@At("RETURN"))
    private void am$share(CallbackInfo ci) {
        if (!Feature.MEM_IDS.on()) return;
        namespace=SharedNames.keep(namespace);
        path=SharedNames.keep(path);
    }
}
