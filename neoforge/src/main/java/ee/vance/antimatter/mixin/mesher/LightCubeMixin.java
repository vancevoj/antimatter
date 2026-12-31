package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.modern.Cube;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Unique;

/** The light of a block and how dark it makes its corners: remembered for the whole section instead of the last hundred blocks. */
@Mixin(BlockModelLighter.Cache.class)
abstract class LightCubeMixin {
    @Shadow private boolean enabled;
    @Shadow @Final private LightCoordsUtil.BrightnessGetter cachedBrightnessGetter;
    @Unique private Cube antimatter$cube;

    @Inject(method = "enable", at = @At("RETURN"))
    private void antimatter$open(CallbackInfo ci) {
        antimatter$cube = Cube.current();
    }

    @Inject(method = "disable", at = @At("RETURN"))
    private void antimatter$close(CallbackInfo ci) {
        antimatter$cube = null;
    }

    /** @author Antimatter
     *  @reason arrays instead of a hash map of a hundred */
    @Overwrite
    public int getLightCoords(BlockState state, BlockAndTintGetter level, BlockPos pos) {
        Cube c = antimatter$cube;
        int i = c == null ? -1 : c.at(pos.getX(), pos.getY(), pos.getZ());
        if (i < 0) return LightCoordsUtil.getLightCoords(enabled ? cachedBrightnessGetter : LightCoordsUtil.BrightnessGetter.DEFAULT, level, state, pos);
        if (state.isEmissiveRendering(level, pos)) return LightCoordsUtil.FULL_BRIGHT;
        int p = c.light[i];
        if (p == Cube.UNKNOWN) c.light[i] = p = LightCoordsUtil.BrightnessGetter.DEFAULT.packedBrightness(level, pos);
        int own = state.getLightEmission(level, pos);
        return LightCoordsUtil.block(p) < own ? LightCoordsUtil.withBlock(p, own) : p;
    }

    /** @author Antimatter
     *  @reason arrays instead of a hash map of a hundred */
    @Overwrite
    public float getShadeBrightness(BlockState state, BlockAndTintGetter level, BlockPos pos) {
        Cube c = antimatter$cube;
        int i = c == null ? -1 : c.at(pos.getX(), pos.getY(), pos.getZ());
        if (i < 0) return state.getShadeBrightness(level, pos);
        float s = c.shade[i];
        return s == s ? s : (c.shade[i] = state.getShadeBrightness(level, pos));
    }
}
