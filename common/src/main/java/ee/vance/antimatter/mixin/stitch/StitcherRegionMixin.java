package ee.vance.antimatter.mixin.stitch;

import ee.vance.antimatter.boot.StitchFast;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The atlas stitcher's search, without its quadratic re-walk. For every sprite the stitcher walks the whole tree of
 * regions placed so far, in order, and takes the first free leaf it fits; with thousands of same-size sprites
 * (most are 16x16) that is a full walk per sprite, the single hottest thing of the 174-mod pack's resource reload.
 *
 * <p>A region remembers the size of the last holder its subtree refused. A refusal leaves nothing changed (a leaf only
 * splits when it accepts) and means no free leaf in the subtree was that large; later placements only split free
 * leaves into smaller pieces. So the subtree refuses every later holder of that size too, and is skipped for it.
 * Sprites arrive sorted by height then width, so this is the case that repeats. Same regions, same order, same
 * result as the full walk.
 */
@Mixin(targets = "net.minecraft.client.renderer.texture.Stitcher$Region")
public abstract class StitcherRegionMixin {
    @Unique
    private int antimatter$refusedW = -1;
    @Unique
    private int antimatter$refusedH = -1;

    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void antimatter$skipKnownRefusal(@Coerce Object holder, CallbackInfoReturnable<Boolean> cir) {
        if (StitchFast.active() && antimatter$refusedW >= 0) {
            StitcherHolderAccess h = (StitcherHolderAccess) holder;
            if (h.antimatter$width() == antimatter$refusedW && h.antimatter$height() == antimatter$refusedH) {
                cir.setReturnValue(false);
            }
        }
    }

    @Inject(method = "add", at = @At("RETURN"))
    private void antimatter$rememberRefusal(@Coerce Object holder, CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ() && StitchFast.active()) {
            StitcherHolderAccess h = (StitcherHolderAccess) holder;
            antimatter$refusedW = h.antimatter$width();
            antimatter$refusedH = h.antimatter$height();
        }
    }
}
