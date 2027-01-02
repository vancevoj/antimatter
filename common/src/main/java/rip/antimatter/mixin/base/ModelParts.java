package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.block.model.MultipartBakedModel;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import java.util.*;
import com.google.common.base.Predicate;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.client.renderer.block.model.*;

@Mixin(MultipartBakedModel.class)
abstract class ModelParts {
    @Shadow @Final private Map<Predicate<IBlockState>,IBakedModel> selectors;
    @Unique private final Map<IBlockState,IBakedModel[]> am$parts = new java.util.concurrent.ConcurrentHashMap<>();

    @Inject(method="getQuads",at=@At("HEAD"),cancellable=true)
    private void am$select(IBlockState state,EnumFacing side,long seed,CallbackInfoReturnable<List<BakedQuad>> ci) {
        if (!Feature.MEM_MULTIPART.on() || state==null) return;
        IBakedModel[] models=am$parts.get(state);
        if (models==null) {
            boolean listed=false;
            for (IBlockState known:state.getBlock().getBlockState().getValidStates()) if (state==known) { listed=true; break; }
            if (!listed) return;
            List<IBakedModel> result=new ArrayList<>();
            for (Map.Entry<Predicate<IBlockState>,IBakedModel> entry:selectors.entrySet())
                if (entry.getKey().apply(state)) result.add(entry.getValue());
            am$parts.put(state,models=result.toArray(new IBakedModel[0]));
        }
        List<BakedQuad> quads=new ArrayList<>();
        for (IBakedModel part:models) quads.addAll(part.getQuads(state,side,seed++));
        ci.setReturnValue(quads);
    }
}
