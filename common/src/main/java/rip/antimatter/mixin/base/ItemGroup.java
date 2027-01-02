package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.entity.RenderItem;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.WorldRenderer;
import java.util.List;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.item.ItemStack;

@Mixin(RenderItem.class)
abstract class ItemGroup {
    @Inject(method="renderQuads",at=@At("HEAD"),cancellable=true)
    private void am$emit(WorldRenderer buffer,List<BakedQuad> quads,int color,ItemStack stack,CallbackInfo ci) {
        if (rip.antimatter.entity.ItemLists.emit(buffer,quads,color)) ci.cancel();
    }
}
