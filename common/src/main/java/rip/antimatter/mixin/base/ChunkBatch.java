package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import rip.antimatter.frame.ChunkFlow;

@Mixin(Minecraft.class)
abstract class ChunkBatch {
    @Inject(method="runGameLoop",at=@At("HEAD"))
    private void am$start(CallbackInfo ci) { ChunkFlow.begin(); }
    @Redirect(method="runGameLoop",at=@At(value="INVOKE",target="Ljava/util/Queue;isEmpty()Z",remap=false),require=0)
    private boolean am$limit(java.util.Queue<?> scheduled) { return ChunkFlow.stop(scheduled.isEmpty()); }
}
