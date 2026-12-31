package ee.vance.antimatter.mixin.stitch;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import ee.vance.antimatter.boot.MovingFrames;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.texture.SpriteContents;
import org.spongepowered.asm.mixin.Mixin;

/** The pictures of a moving sprite are made when they are drawn, not all at once (see {@link MovingFrames}). */
@Mixin(SpriteContents.class)
abstract class MovingFramesMixin {
    @WrapMethod(method = "createAnimationState")
    private SpriteContents.AnimationState antimatter$later(GpuBufferSlice settings, int size, Operation<SpriteContents.AnimationState> own) {
        SpriteContents self = (SpriteContents) (Object) this;
        SpriteContents.AnimatedTexture moving = self.animatedTexture;
        if (moving == null || !Feature.BOOT_STITCH_FAST.on()) return own.call(settings, size);
        GpuBufferSlice[] levels = new GpuBufferSlice[self.byMipLevel.length];
        for (int l = 0; l < levels.length; l++) levels[l] = settings.slice((long) l * size, size);
        return self.new AnimationState(moving, new MovingFrames(self, moving.frameRowSize), levels);
    }
}
