package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.texture.Stitcher;

@Mixin(targets="net.minecraft.client.renderer.texture.Stitcher$Slot")
abstract class SlotSizes {
    @Unique private long am$rejected=-1L;
    @Inject(method="addSlot", at=@At("HEAD"),cancellable=true)
    private void am$known(Stitcher.Holder sprite,CallbackInfoReturnable<Boolean> result) {
        if (Feature.BOOT_STITCH_FAST.on() && am$rejected==((long)sprite.getWidth()<<32 | sprite.getHeight()&0xffffffffL))
            result.setReturnValue(false);
    }

    @Inject(method="addSlot", at=@At("RETURN"))
    private void am$remember(Stitcher.Holder sprite,CallbackInfoReturnable<Boolean> result) {
        if (Feature.BOOT_STITCH_FAST.on() && !result.getReturnValue())
            am$rejected=(long)sprite.getWidth()<<32 | sprite.getHeight()&0xffffffffL;
    }
}
