package ee.vance.antimatter.mixin.supportonce;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.boot.stage.ShapeOnce;
import net.minecraft.world.level.block.Blocks;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Blocks.class)
public abstract class RebuildSupportMixin {
    @WrapMethod(method = "rebuildCache")
    private static void antimatter$rebuild(Operation<Void> original) {
        ShapeOnce.rebuild(() -> original.call());
    }
}
