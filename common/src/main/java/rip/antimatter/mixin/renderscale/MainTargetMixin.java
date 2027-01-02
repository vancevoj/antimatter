package rip.antimatter.mixin.renderscale;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.RenderTarget;
import rip.antimatter.scale.RenderScale;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** While the world is drawn into a target of its own size, that one is the game's main target for whoever asks. */
@Mixin(Minecraft.class)
abstract class MainTargetMixin {
    @ModifyReturnValue(method = "getMainRenderTarget", at = @At("RETURN"))
    private RenderTarget antimatter$world(RenderTarget main) {
        return RenderScale.main(main);
    }
}
