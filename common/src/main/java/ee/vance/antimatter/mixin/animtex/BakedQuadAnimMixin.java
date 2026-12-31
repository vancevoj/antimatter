package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.animtex.SpriteSlot;
import ee.vance.antimatter.animtex.SpriteState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Emitting a baked quad reads its vertex data (UVs included): a use of its sprite. */
@Mixin(BakedQuad.class)
public abstract class BakedQuadAnimMixin {
    @Shadow
    @Final
    protected TextureAtlasSprite sprite;

    @ModifyReturnValue(method = "getVertices", at = @At("RETURN"))
    private int[] antimatter$used(int[] vertices) {
        TextureAtlasSprite sp = sprite;
        if (sp != null) {
            SpriteState s = ((SpriteSlot) sp).antimatter$anim();
            if (s != null) {
                s.touch();
            }
        }
        return vertices;
    }
}
