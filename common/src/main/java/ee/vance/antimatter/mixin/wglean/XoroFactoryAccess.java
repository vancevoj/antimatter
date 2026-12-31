package ee.vance.antimatter.mixin.wglean;

import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** worldgen.lean: the two seeds of a Xoroshiro positional factory, for PosRandom's seeding. */
@Mixin(XoroshiroRandomSource.XoroshiroPositionalRandomFactory.class)
public interface XoroFactoryAccess {
    @Accessor("seedLo")
    long antimatter$seedLo();

    @Accessor("seedHi")
    long antimatter$seedHi();
}
