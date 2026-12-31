package ee.vance.antimatter.mixin.palettereads;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.chunks.PaletteReads;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Keep the container's one volatile snapshot, including during palette resize. Only its two lookups change. */
@Mixin(PalettedContainer.class)
public abstract class PalettedContainerReadMixin<T> {
    @WrapOperation(method = "get(I)Ljava/lang/Object;", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/BitStorage;get(I)I"))
    private int antimatter$paletteIndex(BitStorage storage, int index, Operation<Integer> original) {
        if (!PaletteReads.clear()) {
            return PaletteReads.direct() ? storage.get(index) : original.call(storage, index);
        }
        if (!Feature.PALETTE_READS.on() || storage.getClass() != SimpleBitStorage.class) {
            return storage.get(index);
        }
        try {
            return PaletteReads.id((SimpleBitStorage) storage, index);
        } catch (IllegalArgumentException invalidIndex) {
            throw invalidIndex;
        } catch (Throwable t) {
            Guard.fail(Feature.PALETTE_READS, t);
            return original.call(storage, index);
        }
    }

    @WrapOperation(method = "get(I)Ljava/lang/Object;", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/chunk/Palette;valueFor(I)Ljava/lang/Object;"))
    private T antimatter$paletteValue(Palette<T> palette, int id, Operation<T> original) {
        // The only call here is the palette's own valueFor. Preserve its exceptions, including invalid ids,
        // without retrying third-party palette code.
        if (!PaletteReads.clear()) {
            return PaletteReads.direct() ? palette.valueFor(id) : original.call(palette, id);
        }
        return Feature.PALETTE_READS.on() ? PaletteReads.value(palette, id) : palette.valueFor(id);
    }
}
