package ee.vance.antimatter.mixin.rendercore;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.rendercore.FastShader;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Every textured render type's setup calls {@code setFilter}, which binds the texture and sets its two filter
 * parameters again, before every draw. A texture whose filters this method already set to the same values, with no
 * other filter change through vanilla's wrapper since, is only bound (the bind stays, other code may rely on it).
 */
@Mixin(AbstractTexture.class)
public abstract class AbstractTextureCoreMixin {
    @Shadow protected boolean blur;
    @Shadow protected boolean mipmap;

    @Shadow
    public abstract int getId();

    @Shadow
    public abstract void bind();

    @Unique private int antimatter$id = -1;
    @Unique private int antimatter$min = -1;
    @Unique private int antimatter$mag = -1;
    @Unique private long antimatter$gen = -1;

    @Inject(method = "setFilter", at = @At("HEAD"), cancellable = true)
    private void antimatter$setFilter(boolean blur, boolean mipmap, CallbackInfo ci) {
        if (!FastShader.textures() || !RenderSystem.isOnRenderThread()) {
            antimatter$id = -1;
            return;
        }
        int min = blur ? (mipmap ? 9987 : 9729) : (mipmap ? 9986 : 9728);
        int mag = blur ? 9729 : 9728;
        int id = this.getId();
        if (id == antimatter$id && min == antimatter$min && mag == antimatter$mag && antimatter$gen == FastShader.textureParamGen) {
            this.blur = blur;
            this.mipmap = mipmap;
            this.bind();
            FastShader.countFilterSkip();
            ci.cancel();
            return;
        }
        // vanilla's body sets them now (its two parameter calls are not counted as foreign changes)
        antimatter$id = id;
        antimatter$min = min;
        antimatter$mag = mag;
        FastShader.inSetFilter = true;
        antimatter$gen = FastShader.textureParamGen;
    }

    @Inject(method = "setFilter", at = @At("RETURN"))
    private void antimatter$setFilterEnd(boolean blur, boolean mipmap, CallbackInfo ci) {
        FastShader.inSetFilter = false;
    }
}
