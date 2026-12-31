package ee.vance.antimatter.mixin.animtex;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import ee.vance.antimatter.animtex.SpriteSlot;
import ee.vance.antimatter.animtex.SpriteState;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Every read of a tracked sprite's UVs or atlas position is a use (no allocation on these hot getters). */
@Mixin(TextureAtlasSprite.class)
public abstract class TextureAtlasSpriteAnimMixin implements SpriteSlot {
    @Unique
    private SpriteState antimatter$anim;

    @Override
    public SpriteState antimatter$anim() {
        return antimatter$anim;
    }

    @Override
    public void antimatter$setAnim(SpriteState state) {
        antimatter$anim = state;
    }

    @org.spongepowered.asm.mixin.injection.Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$created(net.minecraft.resources.ResourceLocation atlas, net.minecraft.client.renderer.texture.SpriteContents contents,
                                    int originX, int originY, int x, int y, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        ee.vance.antimatter.animtex.AnimTex.spriteCreated((TextureAtlasSprite) (Object) this, atlas, contents);
    }

    @ModifyReturnValue(method = {"getU0", "getU1", "getV0", "getV1", "getU", "getV", "getUOffset", "getVOffset", "uvShrinkRatio"}, at = @At("RETURN"))
    private float antimatter$usedF(float value) {
        SpriteState s = antimatter$anim;
        if (s != null) {
            s.touch();
        }
        return value;
    }

    @ModifyReturnValue(method = {"getX", "getY"}, at = @At("RETURN"))
    private int antimatter$usedI(int value) {
        SpriteState s = antimatter$anim;
        if (s != null) {
            s.touch();
        }
        return value;
    }
}
