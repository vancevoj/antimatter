package ee.vance.antimatter.mixin.wglean;

import com.google.common.base.Suppliers;
import ee.vance.antimatter.worldgen.WorldgenLean;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.function.Function;
import java.util.function.Supplier;

/**
 * worldgen.lean: the surface context's biome for the current block, one resettable lazy supplier per context instead
 * of a new lambda and a new memoizing supplier for every block height of every new chunk (13 MB/s on a 4 thread
 * computer in flight). The same lookup with the same position written runs at the same first use; nothing in vanilla
 * keeps an earlier block's supplier. Vanilla's body stays as the fallback.
 */
@Mixin(targets = "net.minecraft.world.level.levelgen.SurfaceRules$Context")
public abstract class SurfaceContextLeanMixin implements WorldgenLean.BiomeAt {
    @Shadow @Final private Function<BlockPos, Holder<Biome>> biomeGetter;
    @Shadow @Final private BlockPos.MutableBlockPos pos;
    @Shadow long lastUpdateY;
    @Shadow Supplier<Holder<Biome>> biome;
    @Shadow int blockY;
    @Shadow int waterHeight;
    @Shadow int stoneDepthBelow;
    @Shadow int stoneDepthAbove;

    @Unique private WorldgenLean.LazyBiome antimatter$lazy;

    @Override
    public Holder<Biome> antimatter$biomeAt(int x, int y, int z) {
        return this.biomeGetter.apply(this.pos.set(x, y, z));
    }

    /**
     * @author Antimatter (worldgen.lean)
     * Access transformers can expose updateY as public. An overwrite cannot reduce that access.
     * @reason One lazy biome per context, reset per block height: same lookup at the same first use, no allocation.
     */
    @Overwrite
    public void updateY(int stoneDepthAbove, int stoneDepthBelow, int waterHeight, int blockX, int blockY, int blockZ) {
        this.lastUpdateY++;
        if (WorldgenLean.on()) {
            WorldgenLean.LazyBiome lazy = this.antimatter$lazy;
            if (lazy == null) {
                lazy = this.antimatter$lazy = new WorldgenLean.LazyBiome(this);
            }
            this.biome = lazy.reset(blockX, blockY, blockZ);
        } else {
            this.biome = Suppliers.memoize(() -> this.biomeGetter.apply(this.pos.set(blockX, blockY, blockZ)));
        }
        this.blockY = blockY;
        this.waterHeight = waterHeight;
        this.stoneDepthBelow = stoneDepthBelow;
        this.stoneDepthAbove = stoneDepthAbove;
    }
}
