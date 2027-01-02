package rip.antimatter.land;

import rip.antimatter.core.Feature;
import net.minecraft.util.BlockPos;
import net.minecraft.world.ChunkCoordIntPair;
import net.minecraft.world.*;
import net.minecraft.world.biome.*;
import net.minecraft.world.gen.structure.MapGenStronghold;
import net.minecraft.world.storage.WorldInfo;

import java.util.List;

/** Let the game's own stronghold search run while the local game opens. Its generator
 * reads no live chunks, writes no structures and has a private biome array pool. */
public final class Rings {
    public interface Positions {
        ChunkCoordIntPair[] am$positions();
        List<BiomeGenBase> am$allowed();
        int am$spread();
    }
    private static final class Search extends MapGenStronghold {
        Search(World copy) { worldObj = copy; }
        void locate() { canSpawnStructureAtCoords(0, 0); }
    }
    private static volatile Rings pending;
    private static volatile int used;
    private final long seed;
    private final WorldType type;
    private final String options;
    private volatile Positions finished;

    private Rings(long seed,WorldType type,String options) {
        this.seed=seed; this.type=type; this.options=options;
    }

    public static void begin(WorldSettings settings) {
        if (!Feature.JOIN_RINGS.on() || settings==null || !settings.isMapFeaturesEnabled()) { pending=null; return; }
        Rings old=pending;
        if (old!=null && old.seed==settings.getSeed() && old.type==settings.getTerrainType()
                && java.util.Objects.equals(old.options,settings.getWorldName())) return;
        pending=null;
        WorldType type=settings.getTerrainType();
        if (type!=WorldType.DEFAULT && type!=WorldType.AMPLIFIED && type!=WorldType.LARGE_BIOMES) return;
        Rings rings=new Rings(settings.getSeed(),type,settings.getWorldName());
        pending=rings;
        LandWorker worker=new LandWorker(0,rings::search);
        worker.setName("Antimatter strongholds");
        worker.start();
    }

    private void search() {
        if (!LandWorker.isolated()) return;
        try {
            WorldSettings settings=new WorldSettings(seed,WorldSettings.GameType.CREATIVE,true,false,type).setWorldName(options);
            World copy=new LandSeed.Empty(new WorldInfo(settings,"Rings"),0,null);
            Search generator=new Search(copy);
            generator.locate();
            finished=(Positions)(Object)generator;
        } catch (RuntimeException | LinkageError ignored) {
            rip.antimatter.core.Log.info("Strongholds will use the normal search: "+ignored
                    +(ignored.getStackTrace().length>0 ? " at "+ignored.getStackTrace()[0] : ""));
        }
    }

    public static Positions take(World world, List<BiomeGenBase> allowed) {
        Rings rings=pending;
        if (rings==null || world==null || world.isRemote || !Feature.JOIN_RINGS.on()
                || world.getSeed()!=rings.seed || world.getWorldType()!=rings.type
                || world.getWorldChunkManager().getClass()!=WorldChunkManager.class
                || !java.util.Objects.equals(world.getWorldInfo().getGeneratorOptions(),rings.options)) return null;
        Positions answer=rings.finished;
        if (answer==null || !allowed.equals(answer.am$allowed())) return null;
        pending=null;
        used++;
        return answer;
    }
}
