package ee.vance.antimatter.mixin.wgmore;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import ee.vance.antimatter.worldgen.MoreAtOnce;
import net.minecraft.server.level.ThrottlingChunkTaskDispatcher;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ThrottlingChunkTaskDispatcher.class)
abstract class PlayerChunksMixin {
    @ModifyExpressionValue(method = "popTasks", at = @At(value = "FIELD", target = "Lnet/minecraft/server/level/ThrottlingChunkTaskDispatcher;maxChunksInExecution:I", opcode = Opcodes.GETFIELD))
    private int antimatter$more(int four) {
        return MoreAtOnce.limit(four);
    }
}
