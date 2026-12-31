package ee.vance.antimatter.mixin.stitch;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The padded size the stitcher places (its private record's accessors). */
@Mixin(targets = "net.minecraft.client.renderer.texture.Stitcher$Holder")
public interface StitcherHolderAccess {
    @Invoker("width")
    int antimatter$width();

    @Invoker("height")
    int antimatter$height();
}
