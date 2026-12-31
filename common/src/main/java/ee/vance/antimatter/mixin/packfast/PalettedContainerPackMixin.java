package ee.vance.antimatter.mixin.packfast;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.chunks.PackFast;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerRO;
import org.spongepowered.asm.mixin.Mixin;

/** chunks.packFast: a section's palette compacted for saving through a per thread table ({@link PackFast}). */
@Mixin(PalettedContainer.class)
public abstract class PalettedContainerPackMixin<T> {
    @WrapMethod(method = "pack")
    private PalettedContainerRO.PackedData<T> antimatter$pack(net.minecraft.world.level.chunk.Strategy<T> strategy,
                                                              Operation<PalettedContainerRO.PackedData<T>> original) {
        return PackFast.pack((PalettedContainer<T>) (Object) this, strategy, original::call);
    }
}
