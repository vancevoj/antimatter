package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.Crowd;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Asking the client's world for a block entity can change it: one that is missing is made and put into the chunk's table, one that is gone is taken out, and unlike the server
 * the client never asks which thread it is on. The other half of a chest and the shape of a shulker box or a moving block are asked for that way. On any other core than the
 * game's nothing is changed: the crowd gives the entity back to the game thread, everybody else hears that there is none, which is also what a new one looks like.
 */
@Mixin(LevelChunk.class)
abstract class BlockEntityHomeMixin {
    @Shadow @Final private Level level;

    @Unique
    private boolean antimatter$away() {
        if (!level.isClientSide() || Minecraft.getInstance().isSameThread()) return false;
        Crowd.GameThreadOnly.check();
        return true;
    }

    @WrapOperation(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
            at = @At(value = "INVOKE", target = "Ljava/util/Map;remove(Ljava/lang/Object;)Ljava/lang/Object;"))
    private Object antimatter$keep(Map<?, ?> table, Object pos, Operation<Object> game) {
        return antimatter$away() ? null : game.call(table, pos);
    }

    @WrapOperation(method = "getBlockEntity(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/chunk/LevelChunk$EntityCreationType;)Lnet/minecraft/world/level/block/entity/BlockEntity;",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;createBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"))
    private BlockEntity antimatter$make(LevelChunk chunk, BlockPos pos, Operation<BlockEntity> game) {
        return antimatter$away() ? null : game.call(chunk, pos);
    }
}
