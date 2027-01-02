package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.chunk.Chunk;

@Mixin(World.class)
abstract class BlockEntityTicks {
    @Unique private Chunk am$loaded;
    @Inject(method="updateEntities",at=@At("HEAD"))
    private void am$reset(CallbackInfo ci) { am$loaded=null; }
    @Redirect(method="updateEntities",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/World;blockExists(III)Z"),require=0)
    private boolean am$loaded(World world,int x,int y,int z) {
        if (!Feature.SIM_BE_DISPATCH.on() || world.isRemote) return world.blockExists(x,y,z);
        int cx=x>>4,cz=z>>4;
        if (am$loaded!=null && am$loaded.xPosition==cx && am$loaded.zPosition==cz && am$loaded.isChunkLoaded) return true;
        if (!world.blockExists(x,y,z)) return false;
        am$loaded=world.getChunkProvider().provideChunk(cx,cz);
        return true;
    }
}
