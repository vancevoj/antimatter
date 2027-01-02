package rip.antimatter.land;

import rip.antimatter.core.Feature;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.*;
import net.minecraft.world.biome.*;
import net.minecraft.world.gen.structure.MapGenStronghold;
import net.minecraft.world.storage.WorldInfo;

import java.util.List;

/** Let the game's own stronghold search run while the local game opens. Its generator
 * reads no live chunks, writes no structures and has a private biome array pool. */
public final class Rings {
    public interface Positions {
        ChunkPos[] am$positions();
        List<Biome> am$allowed();
        int am$spread();
    }
    private static final class Search extends MapGenStronghold {
        Search(World copy) { world=copy; }

        @Override protected void initializeStructureData(World ignored) {
            // No previously saved structures in this scratch search.
        }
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
                && java.util.Objects.equals(old.options,settings.getGeneratorOptions())) return;
        pending=null;
        WorldType type=settings.getTerrainType();
        if (type!=WorldType.DEFAULT && type!=WorldType.AMPLIFIED && type!=WorldType.LARGE_BIOMES) return;
        Rings rings=new Rings(settings.getSeed(),type,settings.getGeneratorOptions());
        pending=rings;
        LandWorker worker=new LandWorker(0,rings::search);
        worker.setName("Antimatter strongholds");
        worker.start();
    }

    private void search() {
        if (!LandWorker.isolated()) return;
        try {
            WorldSettings settings=new WorldSettings(seed,GameType.CREATIVE,true,false,type).setGeneratorOptions(options);
            World copy=new LandSeed.Empty(new WorldInfo(settings,"Rings"),0,null);
            Search generator=new Search(copy);
            generator.getNearestStructurePos(copy,BlockPos.ORIGIN,false);
            finished=(Positions)(Object)generator;
        } catch (RuntimeException | LinkageError ignored) {
            rip.antimatter.core.Log.info("Strongholds will use the normal search: "+ignored
                    +(ignored.getStackTrace().length>0 ? " at "+ignored.getStackTrace()[0] : ""));
        }
    }

    public static Positions take(World world, List<Biome> allowed) {
        Rings rings=pending;
        if (rings==null || world==null || world.isRemote || !Feature.JOIN_RINGS.on()
                || world.getSeed()!=rings.seed || world.getWorldType()!=rings.type
                || world.getBiomeProvider().getClass()!=BiomeProvider.class
                || !java.util.Objects.equals(world.getWorldInfo().getGeneratorOptions(),rings.options)) return null;
        Positions answer=rings.finished;
        if (answer==null || !allowed.equals(answer.am$allowed())) return null;
        pending=null;
        used++;
        return answer;
    }
}
