package ee.vance.antimatter.mixin.stitch;

import ee.vance.antimatter.boot.StitchFast;
import net.minecraft.client.renderer.texture.Stitcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Times every stitch. */
@Mixin(Stitcher.class)
public abstract class StitcherMixin<T extends Stitcher.Entry> {
    @Shadow
    @Final
    private int mipLevel;
    @Shadow
    @Final
    private int maxWidth;
    @Shadow
    @Final
    private int maxHeight;
    @Shadow
    @Final
    private List<?> texturesToBeStitched;

    private long antimatter$t0;

    @Inject(method = "stitch", at = @At("HEAD"))
    private void antimatter$start(CallbackInfo ci) {
        antimatter$t0 = System.nanoTime();
    }

    @Inject(method = "stitch", at = @At("RETURN"))
    @SuppressWarnings("unchecked")
    private void antimatter$done(CallbackInfo ci) {
        StitchFast.stitched(texturesToBeStitched.size(), System.nanoTime() - antimatter$t0, maxWidth, maxHeight, mipLevel);
    }
}
