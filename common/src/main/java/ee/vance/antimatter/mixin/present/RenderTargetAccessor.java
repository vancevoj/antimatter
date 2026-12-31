package ee.vance.antimatter.mixin.present;

import com.mojang.blaze3d.pipeline.RenderTarget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(RenderTarget.class)
public interface RenderTargetAccessor {
    /** The raw field, so our own blit-state replay does not count as a read. */
    @Accessor("colorTextureId")
    int antimatter$colorTexture();
}
