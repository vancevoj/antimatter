package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.entity.Items;
import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.RenderItem;
import net.minecraft.client.renderer.block.model.IBakedModel;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game draws all items with blending on. Most have no half transparent pixels and can be drawn like anything solid. */
@Mixin(RenderItem.class)
abstract class ItemMixin {
    @Unique private static final String am$itemIn = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/renderer/block/model/IBakedModel;)V";
    @Unique private boolean am$solid;

    @Inject(method = am$itemIn, at = @At("HEAD")) private void am$begin(ItemStack stack, IBakedModel model, CallbackInfo ci) {
        GL.object(true);
        am$solid = !stack.isEmpty() && Items.solid(model);
        if (am$solid) GL.solid(1);
    }

    @Inject(method = am$itemIn, at = @At("RETURN")) private void am$end(ItemStack stack, IBakedModel model, CallbackInfo ci) {
        if (am$solid) GL.solid(-1);
        am$solid = false;
        GL.object(false);
    }
}
