package ee.vance.antimatter.mixin.atlascache;

import com.mojang.blaze3d.platform.NativeImage;
import ee.vance.antimatter.boot.stage.SpriteAnimation;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SpriteContents.class)
abstract class SpriteAnimationMixin implements SpriteAnimation {
    @Unique private AnimationMetadataSection antimatter$frames;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$remember(ResourceLocation id, FrameSize size, NativeImage image, AnimationMetadataSection section, CallbackInfo ci) {
        if (section != AnimationMetadataSection.EMPTY) antimatter$frames = section;
    }

    @Override public AnimationMetadataSection antimatter$animation() {
        return antimatter$frames;
    }
}
