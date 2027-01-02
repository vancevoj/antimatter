package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.RegionRenderCache;
import net.minecraft.init.Blocks;
import net.minecraft.util.BlockPos;
import net.minecraft.world.ChunkCache;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.EmptyChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Keep a lake from drawing a second, vertical wall of water against the client's blank chunk.
 * Only the one-block border of the render cache changes. The world and loaded neighbours stay intact. */
@Mixin(RegionRenderCache.class)
abstract class WaterEdge extends ChunkCache {
    private WaterEdge(World world, BlockPos from, BlockPos to, int pad) { super(world, from, to, pad); }

    // An empty chunk also reports full sun at every depth. Carry the bordering
    // lake's skylight into the cache so it cannot light a stripe on the lakebed.
    @Redirect(method = "getCombinedLight", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/ChunkCache;getCombinedLight(Lnet/minecraft/util/BlockPos;I)I"))
    private int am$shoreLight(ChunkCache cache, BlockPos p, int minimum) {
        int light = super.getCombinedLight(p, minimum);
        if ((light >>> 20) != 15 || p.getY() >= worldObj.getSeaLevel()) return light;
        BlockPos top = am$source(p, worldObj.getSeaLevel() - 1);
        if (top == null) return light;
        int beside = super.getCombinedLight(top.add(0, p.getY() - top.getY(), 0), minimum);
        return (light & 0xfffff) | (beside & 0xf00000);
    }

    @Redirect(method = "getBlockStateRaw", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/chunk/Chunk;getBlockState(Lnet/minecraft/util/BlockPos;)Lnet/minecraft/block/state/IBlockState;"))
    private IBlockState am$water(Chunk chunk, BlockPos p) {
        if (chunk instanceof EmptyChunk && p.getY() < worldObj.getSeaLevel() && am$source(p, p.getY()) != null)
            return Blocks.water.getDefaultState();
        return chunk.getBlockState(p);
    }

    /** Locate a pair of still water blocks just inside an unloaded render border. */
    @Unique private BlockPos am$source(BlockPos p, int height) {
        int x = (p.getX() >> 4) - chunkX, z = (p.getZ() >> 4) - chunkZ;
        if ((x == 1 && z == 1) || chunkArray.length != 3 || x < 0 || x > 2 || z < 0 || z > 2
                || chunkArray[x].length != 3 || !(chunkArray[x][z] instanceof EmptyChunk)
                || !Feature.DISTANT_LAND.on()) return null;
        int dx = 1 - x, dz = 1 - z;
        if ((dx != 0 && (p.getX() & 15) != (dx > 0 ? 15 : 0))
                || (dz != 0 && (p.getZ() & 15) != (dz > 0 ? 15 : 0))) return null;
        Chunk here = chunkArray[1][1];
        if (here == null || here instanceof EmptyChunk) return null;
        BlockPos edge = p.add(dx, height - p.getY(), dz);
        IBlockState still = Blocks.water.getDefaultState();
        return here.getBlockState(edge) == still && here.getBlockState(edge.add(dx, 0, dz)) == still ? edge : null;
    }
}
