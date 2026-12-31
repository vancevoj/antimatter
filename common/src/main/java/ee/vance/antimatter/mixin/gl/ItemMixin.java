package ee.vance.antimatter.mixin.gl;

import ee.vance.antimatter.gl.GL;
import net.minecraft.client.renderer.entity.RenderItem;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 1.8.9 quads carry no sprite. Preserve blending and order for every item. */
@Mixin(RenderItem.class)
abstract class ItemMixin {
    @Unique private static final String am$itemIn = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/resources/model/IBakedModel;)V";

    @Inject(method = am$itemIn, at = @At("HEAD")) private void am$begin(ItemStack stack, IBakedModel model, CallbackInfo ci) {
        GL.object(true);
    }

    @Inject(method = am$itemIn, at = @At("RETURN")) private void am$end(ItemStack stack, IBakedModel model, CallbackInfo ci) {
        GL.object(false);
    }
}
