package ee.vance.antimatter.mixin.quad;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.resources.model.geometry.ItemQuads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A noted down item remembers whose faces it holds. */
@Mixin(SubmitNodeCollection.class)
abstract class ItemWholeMixin {
    @ModifyExpressionValue(method = "submitItem", at = @At(value = "NEW", target = "net/minecraft/client/renderer/feature/ItemFeatureRenderer$Submit"))
    private ItemFeatureRenderer.Submit antimatter$whose(ItemFeatureRenderer.Submit made, @Local(argsOnly = true) ItemQuads quads) {
        made.antimatter$of = quads;
        return made;
    }
}
