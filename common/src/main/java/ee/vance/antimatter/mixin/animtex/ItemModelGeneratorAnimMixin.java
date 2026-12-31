package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.renderer.block.model.ItemModelGenerator;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import org.spongepowered.asm.mixin.Mixin;

import java.util.function.Function;

/**
 * Item models generated from a sprite (NeoForge's seam fix reads its UVs) are baked, not drawn: the quads they make are
 * caught when the item is drawn, as for blocks.
 */
@Mixin(ItemModelGenerator.class)
public abstract class ItemModelGeneratorAnimMixin {
    @WrapMethod(method = "generateBlockModel")
    private BlockModel antimatter$baking(Function<Material, TextureAtlasSprite> spriteGetter, BlockModel model, Operation<BlockModel> original) {
        AnimTex.baking(true);
        try {
            return original.call(spriteGetter, model);
        } finally {
            AnimTex.baking(false);
        }
    }
}
