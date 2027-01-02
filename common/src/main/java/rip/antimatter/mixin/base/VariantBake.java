package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.ModelBakery;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.*;
import net.minecraft.client.renderer.block.model.*;

@Mixin(ModelBakery.class)
abstract class VariantBake {
    @Shadow private IBakedModel createRandomModelForVariantList(VariantList variants,String name) { throw new AssertionError(); }
    @Unique private final Map<VariantList,IBakedModel> am$keys=new LinkedHashMap<>();
    @Redirect(method="bakeBlockModels",at=@At(value="INVOKE",
            target="Lnet/minecraft/client/renderer/block/model/ModelBakery;createRandomModelForVariantList(Lnet/minecraft/client/renderer/block/model/VariantList;Ljava/lang/String;)Lnet/minecraft/client/renderer/block/model/IBakedModel;"),require=0)
    private IBakedModel am$bake(ModelBakery owner,VariantList variants,String name) {
        if (!Feature.BOOT_MODEL_KEYS.on()) return createRandomModelForVariantList(variants,name);
        IBakedModel model=am$keys.get(variants);
        if (model==null) {
            model=createRandomModelForVariantList(variants,name);
            if (model!=null) am$keys.put(variants,model);
        }
        return model;
    }

    @Inject(method="bakeBlockModels",at=@At("RETURN"),require=0)
    private void am$end(CallbackInfo ci) { am$keys.clear(); }
}
