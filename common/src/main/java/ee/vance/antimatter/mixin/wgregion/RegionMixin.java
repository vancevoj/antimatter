package ee.vance.antimatter.mixin.wgregion;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.GenerationChunkHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.util.StaticCache2D;
import net.minecraft.world.attribute.EnvironmentAttributeReader;
import net.minecraft.world.attribute.EnvironmentAttributeSystem;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.status.ChunkStep;
import net.minecraft.world.level.material.FluidState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * worldgen.region: what a step of a new chunk reads through its region. The nine chunks around the middle are kept at
 * hand (every block read asked for distance and allowed status first), and the attributes of the surroundings are put
 * together when a step asks for them, not for each of the five regions of a chunk.
 */
@Mixin(WorldGenRegion.class)
abstract class RegionMixin {
    @Shadow @Final @Mutable private EnvironmentAttributeSystem environmentAttributes;
    @Shadow @Final private StaticCache2D<ChunkAccess> cache;
    @Shadow @Final private int centerChunkX;
    @Shadow @Final private int centerChunkZ;
    @Shadow @Final private int writeRadius;
    @Unique private ChunkAccess[] antimatter$near;

    @Shadow
    private void warnIfReadOutsideWriteZone(int x, int z) {
        throw new AssertionError();
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/attribute/EnvironmentAttributeSystem$Builder;addStaticLayers(Lnet/minecraft/world/level/LevelAccessor;)Lnet/minecraft/world/attribute/EnvironmentAttributeSystem$Builder;"))
    private EnvironmentAttributeSystem.Builder antimatter$later(EnvironmentAttributeSystem.Builder builder, LevelAccessor region, Operation<EnvironmentAttributeSystem.Builder> add) {
        return Feature.WORLDGEN_REGION.on() ? builder : add.call(builder, region);
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/attribute/EnvironmentAttributeSystem$Builder;build()Lnet/minecraft/world/attribute/EnvironmentAttributeSystem;"))
    private EnvironmentAttributeSystem antimatter$none(EnvironmentAttributeSystem.Builder builder, Operation<EnvironmentAttributeSystem> build) {
        return Feature.WORLDGEN_REGION.on() ? null : build.call(builder);
    }

    @Inject(method = "environmentAttributes()Lnet/minecraft/world/attribute/EnvironmentAttributeReader;", at = @At("HEAD"))
    private void antimatter$now(CallbackInfoReturnable<EnvironmentAttributeReader> cir) {
        if (this.environmentAttributes == null) this.environmentAttributes = EnvironmentAttributeSystem.builder().addStaticLayers((WorldGenRegion) (Object) this).build();
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$near(ServerLevel level, StaticCache2D<GenerationChunkHolder> holders, ChunkStep step, ChunkAccess center, CallbackInfo ci) {
        if (!Feature.WORLDGEN_REGION.on() || step.directDependencies().size() < 2) return;
        ChunkAccess[] near = new ChunkAccess[9]; // the cache only holds what the step may read
        for (int x = 0; x < 3; x++) for (int z = 0; z < 3; z++) if (this.cache.contains(this.centerChunkX + x - 1, this.centerChunkZ + z - 1)) near[x * 3 + z] = this.cache.get(this.centerChunkX + x - 1, this.centerChunkZ + z - 1);
        this.antimatter$near = near;
    }

    /**
     * @author Antimatter (worldgen.region)
     * @reason Read for every block a feature looks at: a plain read, no callback object.
     */
    @Overwrite
    public ChunkAccess getChunk(int x, int z) {
        ChunkAccess[] near = this.antimatter$near;
        int dx = x - this.centerChunkX + 1, dz = z - this.centerChunkZ + 1;
        if (near != null && dx >= 0 && dz >= 0 && dx <= 2 && dz <= 2) {
            ChunkAccess c = near[dx * 3 + dz];
            if (c != null) return c;
        }
        return ((WorldGenRegion) (Object) this).getChunk(x, z, ChunkStatus.EMPTY);
    }

    /**
     * @author Antimatter (worldgen.region)
     * @reason The nine chunks a step may write to need no test whether they may be read; everything else asks as before.
     */
    @Overwrite
    public BlockState getBlockState(BlockPos pos) {
        ChunkAccess c = this.antimatter$write(pos);
        if (c != null) return c.getBlockState(pos);
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        this.warnIfReadOutsideWriteZone(x, z);
        return this.getChunk(x, z).getBlockState(pos);
    }

    /**
     * @author Antimatter (worldgen.region)
     * @reason As for blocks.
     */
    @Overwrite
    public FluidState getFluidState(BlockPos pos) {
        ChunkAccess c = this.antimatter$write(pos);
        if (c != null) return c.getFluidState(pos);
        int x = pos.getX() >> 4, z = pos.getZ() >> 4;
        this.warnIfReadOutsideWriteZone(x, z);
        return this.getChunk(x, z).getFluidState(pos);
    }

    @Unique
    private ChunkAccess antimatter$write(BlockPos pos) {
        ChunkAccess[] near = this.antimatter$near;
        if (near == null || this.writeRadius < 1) return null;
        int dx = (pos.getX() >> 4) - this.centerChunkX + 1, dz = (pos.getZ() >> 4) - this.centerChunkZ + 1;
        return dx >= 0 && dz >= 0 && dx <= 2 && dz <= 2 ? near[dx * 3 + dz] : null;
    }
}
