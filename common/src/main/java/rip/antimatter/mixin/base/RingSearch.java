package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.gen.structure.MapGenStronghold;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.gen.structure.MapGenStructure;
import net.minecraft.world.ChunkCoordIntPair;
import java.util.List;
import net.minecraft.world.biome.BiomeGenBase;
import rip.antimatter.land.Rings;

@Mixin(MapGenStronghold.class)
abstract class RingSearch extends MapGenStructure implements Rings.Positions {
    @Shadow private ChunkCoordIntPair[] structureCoords;
    @Shadow private int field_82672_i;
    @Shadow private double field_82671_h;
    @Shadow private List<BiomeGenBase> field_151546_e;

    public ChunkCoordIntPair[] am$positions() { return structureCoords; }
    public List<BiomeGenBase> am$allowed() { return field_151546_e; }
    public int am$spread() { return field_82672_i; }

    @Shadow private boolean ranBiomeCheck;
    @Inject(method = "canSpawnStructureAtCoords", at = @At("HEAD"))
    private void am$ready(CallbackInfoReturnable<Boolean> ci) {
        if (ranBiomeCheck || !getClass().equals(MapGenStronghold.class) || structureCoords.length != 3
                || field_82671_h != 32 || field_82672_i != 3) return;
        Rings.Positions found = Rings.take(worldObj, field_151546_e);
        if (found == null) return;
        System.arraycopy(found.am$positions(), 0, structureCoords, 0, structureCoords.length);
        field_82672_i = found.am$spread();
        ranBiomeCheck = true;
    }
}
