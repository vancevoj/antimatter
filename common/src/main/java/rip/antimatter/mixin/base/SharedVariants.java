package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.early.SharedNames;

@Mixin(ModelResourceLocation.class)
abstract class SharedVariants {
    @Shadow @Final @Mutable private String variant;
    @Inject(method="<init>(I[Ljava/lang/String;)V",at=@At("RETURN"))
    private void am$share(CallbackInfo ci) {
        if (Feature.MEM_IDS.on()) variant=SharedNames.keep(variant);
    }
}
