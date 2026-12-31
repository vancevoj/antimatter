package ee.vance.antimatter.mixin.wgdensity;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.worldgen.DensityPass;
import net.minecraft.core.Holder;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions.HolderHolder;
import org.spongepowered.asm.mixin.Mixin;

/** Leave registry references and unrelated visitors on the original path. */
@Mixin(HolderHolder.class)
public abstract class HolderMappingMixin {
    @WrapMethod(method = "mapAll", require = 0)
    private DensityFunction antimatter$mapHolder(DensityFunction.Visitor visitor, Operation<DensityFunction> original) {
        DensityPass pass = DensityPass.active(visitor);
        HolderHolder node = (HolderHolder) (Object) this;
        if (pass == null || !(node.function() instanceof Holder.Direct<DensityFunction> direct)) {
            return original.call(visitor);
        }
        return pass.holder(node, direct.value());
    }
}
