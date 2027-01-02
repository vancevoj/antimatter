package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.entity.RenderItem;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.ItemStack;
import rip.antimatter.entity.IconAtlas;

@Mixin(RenderItem.class)
abstract class IconCells {
    @Shadow public float zLevel;
    @Inject(method="renderItemIntoGUI",at=@At("HEAD"),cancellable=true)
    private void am$icon(ItemStack item,int x,int y,CallbackInfo ci) {
        if (!rip.antimatter.core.Feature.GUI_ATLAS.on() || item == null) return;
        IBakedModel model = ((RenderItem) (Object) this).getItemModelMesher().getItemModel(item);
        if (IconAtlas.draw(item,model,x,y,zLevel)) ci.cancel();
    }
    @Inject(method="renderItemIntoGUI",at=@At("RETURN"))
    private void am$verify(CallbackInfo ci) { IconAtlas.after(); }

    @Inject(method="onResourceManagerReload",at=@At("HEAD"))
    private void am$reset(CallbackInfo ci) { IconAtlas.clear(); }
}
