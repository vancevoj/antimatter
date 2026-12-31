package ee.vance.antimatter.mixin.simrest;

import ee.vance.antimatter.sim.TickRest;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.ticks.LevelTicks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.tickRest: brings a level's two tables of scheduled ticks and its tracker of simulation levels together. */
@Mixin(ServerLevel.class)
public abstract class ServerLevelRestMixin {
    @Shadow @Final private ServerChunkCache chunkSource;
    @Shadow @Final private LevelTicks<Block> blockTicks;
    @Shadow @Final private LevelTicks<Fluid> fluidTicks;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void am$rest(CallbackInfo ci) {
        ServerLevel self = (ServerLevel) (Object) this;
        TickRest.Table blocks = (TickRest.Table) this.blockTicks, fluids = (TickRest.Table) this.fluidTicks;
        ((TickRest.Tracker) this.chunkSource.chunkMap.getDistanceManager().simulationChunkTracker).am$tables(blocks, fluids);
        blocks.am$simulated(self::shouldTickBlocksAt);
        fluids.am$simulated(self::shouldTickBlocksAt);
    }
}
