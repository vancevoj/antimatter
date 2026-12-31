package ee.vance.antimatter.mixin.simticks;

import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.sim.ChunkTick;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * sim.chunkTick: the random tick picks of tickChunk without a position object or profiler section per pick. Right
 * after the "tickBlocks" profiler section starts, the picks run here and the speed argument reads 0, so vanilla's
 * loop is skipped; the argument is restored before the method's last profiler pop, so the rest of the method and
 * other mods' return hooks (Data Anchor) run and see it as vanilla would.
 */
@Mixin(ServerLevel.class)
public abstract class ServerLevelRandomTickMixin {
    @Unique
    private static int am$saved = -1;

    @ModifyVariable(method = "tickChunk", at = @At(value = "INVOKE_STRING", target = "Lnet/minecraft/util/profiling/ProfilerFiller;popPush(Ljava/lang/String;)V", args = "ldc=tickBlocks", shift = At.Shift.AFTER), argsOnly = true)
    private int am$randomTicks(int speed, @Local(argsOnly = true) LevelChunk chunk) {
        am$saved = -1;
        if (speed <= 0 || !ChunkTick.randomReady()) {
            return speed;
        }
        ServerLevel self = (ServerLevel) (Object) this;
        long before = ChunkTick.ticked;
        boolean done;
        try {
            done = ChunkTick.randomTicks(self, chunk, speed, net.minecraft.util.profiling.Profiler.get());
        } catch (Throwable t) {
            Guard.fail(Feature.SIM_CHUNK_TICK, t);
            if (ChunkTick.ticked != before) {
                // Thrown by a block's own random tick: vanilla would have thrown it too.
                throw t;
            }
            return speed;
        }
        if (done) {
            am$saved = speed;
            return 0;
        }
        return speed;
    }

    @ModifyVariable(method = "tickChunk", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/profiling/ProfilerFiller;pop()V", ordinal = 1), argsOnly = true)
    private int am$restore(int speed) {
        int s = am$saved;
        if (s >= 0) {
            am$saved = -1;
            return s;
        }
        return speed;
    }
}
