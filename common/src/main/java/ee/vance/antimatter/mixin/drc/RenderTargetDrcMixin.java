package ee.vance.antimatter.mixin.drc;

import com.mojang.blaze3d.pipeline.RenderTarget;
import ee.vance.antimatter.drc.RenderTargetDrc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** The main target's colour texture without going through getColorTextureId (direct present watches that call). */
@Mixin(RenderTarget.class)
abstract class RenderTargetDrcMixin implements RenderTargetDrc {
    @Shadow protected int colorTextureId;
    @Shadow protected int depthBufferId;

    @Override
    public int antimatter$drcColorTexture() {
        return this.colorTextureId;
    }

    @Override
    public int antimatter$drcDepthTexture() {
        return this.depthBufferId;
    }
}
