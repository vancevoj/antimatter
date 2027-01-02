package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.WorldServer;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.storage.ExtendedBlockStorage;

@Mixin(WorldServer.class)
abstract class ActiveSections {
    @Unique private static final ExtendedBlockStorage[] am$none=new ExtendedBlockStorage[0];

    @Redirect(method="func_147456_g",at=@At(value="INVOKE",target="Lnet/minecraft/world/chunk/Chunk;getBlockStorageArray()[Lnet/minecraft/world/chunk/storage/ExtendedBlockStorage;"),require=0)
    private ExtendedBlockStorage[] am$ticks(Chunk chunk) {
        ExtendedBlockStorage[] sections=chunk.getBlockStorageArray();
        if (!Feature.SIM_CHUNK_TICK.on()) return sections;
        int last=sections.length-1;
        while (last>=0 && (sections[last]==null || !sections[last].getNeedsRandomTick())) last--;
        if (last<0) return am$none;
        // An earlier tick may change a later section. Always keep the live array in that case.
        return sections;
    }
}
