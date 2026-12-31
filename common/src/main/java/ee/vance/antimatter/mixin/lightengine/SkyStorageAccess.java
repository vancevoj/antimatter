package ee.vance.antimatter.mixin.lightengine;

import net.minecraft.world.level.lighting.SkyLightSectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Vanilla's sky light column bookkeeping (lowest section with data, top section per column), read as vanilla does. */
@Mixin(SkyLightSectionStorage.class)
public interface SkyStorageAccess {
    @Invoker("getBottomSectionY")
    int antimatter$getBottomSectionY();

    @Invoker("getTopSectionY")
    int antimatter$getTopSectionY(long sectionPos);
}
