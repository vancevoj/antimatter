package ee.vance.antimatter.mixin.mesher;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.Cube;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.core.BlockPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.List;

/** Blocks deep in the ground: known to show nothing before each of their faces is asked for. */
@Mixin(ModelBlockRenderer.class)
abstract class BuriedMixin {
    @Shadow @Final private boolean cull;

    @Redirect(method = "tesselateBlock", at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"))
    private boolean antimatter$buried(List<BlockStateModelPart> parts, @Local(argsOnly = true) BlockAndTintGetter level, @Local(argsOnly = true) BlockPos pos) {
        if (parts.isEmpty()) return true;
        if (!cull || !(level instanceof RenderSectionRegion region) || !Cube.buried(region, pos.getX(), pos.getY(), pos.getZ(), parts)) return false;
        parts.clear();
        return true;
    }
}
