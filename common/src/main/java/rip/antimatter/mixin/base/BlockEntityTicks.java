package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.util.BlockPos;
import net.minecraft.world.chunk.Chunk;

@Mixin(World.class)
abstract class BlockEntityTicks {
    @Unique private Chunk am$loaded;
    @Inject(method="updateEntities",at=@At("HEAD"))
    private void am$reset(CallbackInfo ci) { am$loaded=null; }
    @Redirect(method="updateEntities",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/World;isBlockLoaded(Lnet/minecraft/util/BlockPos;)Z"),require=0)
    private boolean am$loaded(World world,BlockPos pos) {
        if (!Feature.SIM_BE_DISPATCH.on() || world.isRemote) return world.isBlockLoaded(pos);
        int x=pos.getX()>>4,z=pos.getZ()>>4;
        if (am$loaded!=null && am$loaded.xPosition==x && am$loaded.zPosition==z && am$loaded.isLoaded()) return true;
        if (!world.isBlockLoaded(pos)) return false;
        am$loaded=world.getChunkProvider().provideChunk(x,z);
        return true;
    }
}
