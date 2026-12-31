package ee.vance.antimatter.mixin.rendercore;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** One texture unit of GlStateManager's binding cache (package-private class): the render core marks it unknown. */
@Mixin(targets = "com.mojang.blaze3d.platform.GlStateManager$TextureState", remap = false)
public interface TextureStateCoreAccessor {
    @Accessor("binding")
    void antimatter$setBinding(int binding);
}
