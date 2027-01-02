package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.SimpleBakedModel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.*;
import net.minecraft.util.EnumFacing;
import net.minecraft.client.renderer.block.model.BakedQuad;

@Mixin(SimpleBakedModel.class)
abstract class SmallFaces {
    @Shadow @Final protected List<BakedQuad> generalQuads;
    @Shadow @Final protected Map<EnumFacing,List<BakedQuad>> faceQuads;
    @Inject(method="<init>",at=@At("RETURN"))
    private void am$trim(CallbackInfo ci) {
        if (!Feature.MEM_MODELS.on()) return;
        if (generalQuads instanceof ArrayList) ((ArrayList<?>)generalQuads).trimToSize();
        for (List<?> face:faceQuads.values()) if (face instanceof ArrayList) ((ArrayList<?>)face).trimToSize();
    }
}
