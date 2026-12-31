package ee.vance.antimatter.mixin.wgmore;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.worldgen.MoreAtOnce;
import net.minecraft.server.level.ChunkTaskPriorityQueue;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only the queue for players has a limit (four); all others take any number of chunks. */
@Mixin(ChunkTaskPriorityQueue.class)
abstract class PlayerChunksMixin {
    @ModifyExpressionValue(method = "pop", at = @At(value = "FIELD", target = "Lnet/minecraft/server/level/ChunkTaskPriorityQueue;maxTasks:I", opcode = Opcodes.GETFIELD))
    private int antimatter$more(int limit) {
        return limit == 4 ? MoreAtOnce.limit(limit) : limit;
    }
}
