package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.gen.structure.MapGenStronghold;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.gen.structure.MapGenStructure;
import net.minecraft.util.math.ChunkPos;
import java.util.List;
import net.minecraft.world.biome.Biome;
import rip.antimatter.land.Rings;

@Mixin(MapGenStronghold.class)
abstract class RingSearch extends MapGenStructure implements Rings.Positions {
    @Shadow private ChunkPos[] structureCoords;
    @Shadow private int spread;
    @Shadow private double distance;
    @Shadow @Final private List<Biome> allowedBiomes;

    public ChunkPos[] am$positions() { return structureCoords; }
    public List<Biome> am$allowed() { return allowedBiomes; }
    public int am$spread() { return spread; }

    @Inject(method="generatePositions",at=@At(value="NEW",target="java/util/Random"),cancellable=true,require=0)
    private void am$ready(CallbackInfo ci) {
        if (!getClass().equals(MapGenStronghold.class) || structureCoords.length!=128 || distance!=32 || spread!=3) return;
        Rings.Positions found=Rings.take(world,allowedBiomes);
        if (found==null) return;
        // The game puts all structures from disk at the start before calculating the remaining rings.
        int first=structureMap.size();
        if (first<structureCoords.length) {
            System.arraycopy(found.am$positions(),first,structureCoords,first,structureCoords.length-first);
            spread=found.am$spread();
        }
        ci.cancel();
    }
}
