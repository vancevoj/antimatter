package ee.vance.antimatter.mixin.chunkready;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.modern.ReadyChunks;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A chunk that was unpacked before only gets its block entities here. */
@Mixin(LevelChunk.class)
abstract class LevelChunkReadyMixin {
    @WrapOperation(method = "replaceWithPacketData", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunkSection;read(Lnet/minecraft/network/FriendlyByteBuf;)V"))
    private void antimatter$section(LevelChunkSection section, FriendlyByteBuf bytes, Operation<Void> original, @Local(argsOnly = true) ClientboundLevelChunkPacketData data) {
        if (!ReadyChunks.holds((LevelChunk) (Object) this, data)) original.call(section, bytes);
    }

    @WrapOperation(method = "replaceWithPacketData", at = @At(value = "INVOKE", target = "Ljava/util/Map;forEach(Ljava/util/function/BiConsumer;)V"))
    private void antimatter$heights(Map<?, ?> heights, BiConsumer<?, ?> set, Operation<Void> original, @Local(argsOnly = true) ClientboundLevelChunkPacketData data) {
        if (!ReadyChunks.holds((LevelChunk) (Object) this, data)) original.call(heights, set);
    }

    @WrapOperation(method = "replaceWithPacketData", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;initializeLightSources()V"))
    private void antimatter$sources(LevelChunk chunk, Operation<Void> original, @Local(argsOnly = true) ClientboundLevelChunkPacketData data) {
        if (!ReadyChunks.holds(chunk, data)) original.call(chunk);
    }
}
