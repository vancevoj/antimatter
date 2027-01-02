package rip.antimatter.mixin.distantland;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Distant land asks the rules of the world's surface for single places, without a chunk ({@code LandCover}). */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context")
public abstract class LandRulesMixin implements rip.antimatter.land.LandRules {
    @Shadow long lastUpdateXZ;
    @Shadow private long lastMinSurfaceLevelUpdate;
    @Shadow private int minSurfaceLevel;

    @Shadow
    protected abstract void updateXZ(int blockX, int blockZ);

    @Shadow
    protected abstract void updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int blockX, int blockY, int blockZ);

    @Override
    public void antimatter$ask(int x, int y, int z, int thick, int water) {
        this.updateXZ(x, z);
        // The rough surface below which no grass grows is worked out from a chunk's noise. What is asked for here always lies above it.
        this.lastMinSurfaceLevelUpdate = this.lastUpdateXZ;
        this.minSurfaceLevel = Integer.MIN_VALUE;
        this.updateY(1, thick, water, x, y, z);
    }
}
