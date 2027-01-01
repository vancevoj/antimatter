package ee.vance.antimatter.mixin.builders;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.RegionRenderCacheBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/** Sizes are in ints. Keep room for four cutout quads per block without growing each worker by 2 MiB. */
@Mixin(RegionRenderCacheBuilder.class)
abstract class RegionBuffersMixin {
    // Four MiB still fits more than six solid faces for every block in a section.
    @ModifyConstant(method = "<init>()V", constant = @Constant(intValue = 2097152), require = 1, allow = 1)
    private int am$solid(int size) {
        return Feature.BUILDERS.on() ? 1048576 : size;
    }

    @ModifyConstant(method = "<init>()V", constant = @Constant(intValue = 131072), require = 2, allow = 2)
    private int am$cutout(int size) {
        return Feature.BUILDERS.on() ? 524288 : size;
    }
}
