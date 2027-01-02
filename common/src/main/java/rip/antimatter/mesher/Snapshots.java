package rip.antimatter.mesher;

import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import rip.antimatter.core.Feature;

/** Invalidate at the palette write, before a worker can publish an old copy. */
public final class Snapshots {
    public interface Version {
        int am$version();
        Snapshot am$current();
        void am$publish(Snapshot snapshot);
    }
    public static final class Snapshot {
        final int version;
        final IBlockState[] cells;
        final boolean water,lava;
        Snapshot(int version,IBlockState[] cells,boolean water,boolean lava) {
            this.version=version;this.cells=cells;this.water=water;this.lava=lava;
        }
    }
    private Snapshots() {}

    public static IBlockState[] cells(ExtendedBlockStorage data) {
        if (!Feature.REGION_COPIES.on() || !(data instanceof Version)) return null;
        Version version=(Version)data;
        Snapshot snapshot=version.am$current();
        int start=version.am$version();
        if ((start&1)!=0) return null;
        if (snapshot!=null && snapshot.version==start) return snapshot.cells;
        IBlockState[] states=new IBlockState[4096];
        boolean water=false,lava=false;
        for (int i=0;i<4096;i++) {
            IBlockState state=data.get(i&15,i>>8,(i>>4)&15);
            states[i]=state;
            Material material=state.getBlock().getMaterial();
            water|=material==Material.water;
            lava|=material==Material.lava;
        }
        if (start!=version.am$version()) return null;
        version.am$publish(new Snapshot(start,states,water,lava));
        return states;
    }

    /** Only skip a scan when each section is known and has no matching material. */
    public static boolean dry(World world,AxisAlignedBB box,Material liquid) {
        if (!Feature.SIM_ENTITY_FLUID.on() || liquid!=Material.water && liquid!=Material.lava) return false;
        int x0=MathHelper.floor_double(box.minX)>>4,x1=MathHelper.ceiling_double_int(box.maxX)>>4;
        int z0=MathHelper.floor_double(box.minZ)>>4,z1=MathHelper.ceiling_double_int(box.maxZ)>>4;
        int y0=Math.max(0,MathHelper.floor_double(box.minY-1)>>4), y1=Math.min(15,MathHelper.ceiling_double_int(box.maxY)>>4);
        if (x1-x0>3 || z1-z0>3) return false;
        for (int x=x0;x<=x1;x++) for (int z=z0;z<=z1;z++) {
            if (!world.isRemote && !world.getChunkProvider().chunkExists(x,z)) return false;
            Chunk chunk=world.getChunkProvider().provideChunk(x,z);
            if (chunk==null || chunk.getClass()!=Chunk.class) return false;
            ExtendedBlockStorage[] stores=chunk.getBlockStorageArray();
            for (int y=y0;y<=y1;y++) {
                ExtendedBlockStorage store=stores[y];
                if (store==null || store.isEmpty()) continue;
                if (!(store instanceof Version)) return false;
                Version version=(Version)store;
                Snapshot s=version.am$current();
                if (s==null || s.version!=version.am$version() || (liquid==Material.water?s.water:s.lava)) return false;
            }
        }
        return true;
    }
}
