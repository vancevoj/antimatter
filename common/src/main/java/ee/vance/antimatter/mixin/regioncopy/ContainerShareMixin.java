package ee.vance.antimatter.mixin.regioncopy;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.modern.Regions;
import net.minecraft.world.level.chunk.PalettedContainer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** chunks.regionCopies: a section whose blocks the builders read is copied before the first change (see {@link Regions}). */
@Mixin(PalettedContainer.class)
public abstract class ContainerShareMixin<T> {
    @SuppressWarnings("unchecked")
    @ModifyExpressionValue(method = {"set(ILjava/lang/Object;)V", "getAndSet(ILjava/lang/Object;)Ljava/lang/Object;", "fillUnchecked"}, at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/chunk/PalettedContainer;data:Lnet/minecraft/world/level/chunk/PalettedContainer$Data;", ordinal = 0))
    private PalettedContainer.Data<T> antimatter$own(PalettedContainer.Data<T> data) {
        PalettedContainer<T> me = (PalettedContainer<T>) (Object) this;
        return me.antimatter$shared == null ? data : Regions.unshare(me);
    }

    /** Read from a packet: everything is replaced, so there is nothing worth copying, and nothing may be reused. */
    @SuppressWarnings("unchecked")
    @ModifyExpressionValue(method = "read", at = @At(value = "FIELD", target = "Lnet/minecraft/world/level/chunk/PalettedContainer;data:Lnet/minecraft/world/level/chunk/PalettedContainer$Data;", ordinal = 0))
    private PalettedContainer.Data<T> antimatter$fresh(PalettedContainer.Data<T> data) {
        PalettedContainer<T> me = (PalettedContainer<T>) (Object) this;
        if (me.antimatter$shared == null) return data;
        me.antimatter$shared = null;
        return null;
    }
}
