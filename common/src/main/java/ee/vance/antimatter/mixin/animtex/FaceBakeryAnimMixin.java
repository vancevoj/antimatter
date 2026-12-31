package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.animtex.AnimTex;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.BlockElementFace;
import net.minecraft.client.renderer.block.model.BlockElementRotation;
import net.minecraft.client.renderer.block.model.FaceBakery;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.core.Direction;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Mixin;

/** Vanilla's quad baking reads sprite UVs to build quads; those reads are not draws (the quads are caught when emitted). */
@Mixin(FaceBakery.class)
public abstract class FaceBakeryAnimMixin {
    @WrapMethod(method = "bakeQuad")
    private BakedQuad antimatter$baking(Vector3f posFrom, Vector3f posTo, BlockElementFace face, TextureAtlasSprite sprite, Direction facing, ModelState transform,
                                        BlockElementRotation rotation, boolean shade, net.minecraft.resources.ResourceLocation model, Operation<BakedQuad> original) {
        AnimTex.baking(true);
        try {
            return original.call(posFrom, posTo, face, sprite, facing, transform, rotation, shade, model);
        } finally {
            AnimTex.baking(false);
        }
    }
}
