package ee.vance.antimatter.mixin.bootprobe;

import ee.vance.antimatter.join.JoinProbe;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Join probe: client packet handling steps (measurement only). */
@Mixin(ClientPacketListener.class)
public abstract class JoinClientProbeMixin {
    private static final String ENSURE = "Lnet/minecraft/network/protocol/PacketUtils;ensureRunningOnSameThread(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketListener;Lnet/minecraft/util/thread/BlockableEventLoop;)V";

    @Inject(method = "handleLevelChunkWithLight", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundLevelChunkWithLightPacket;getLightData()Lnet/minecraft/network/protocol/game/ClientboundLightUpdatePacketData;"), require = 0)
    private void antimatter$chunk(ClientboundLevelChunkWithLightPacket p, CallbackInfo ci) {
        JoinProbe.chunkHandled(p.getX(), p.getZ());
    }

    @Inject(method = "enableChunkLight", at = @At("HEAD"), require = 0)
    private void antimatter$lit(LevelChunk chunk, int x, int z, CallbackInfo ci) {
        JoinProbe.chunkLit(x, z);
    }

    @Inject(method = "handleMovePlayer", at = @At("RETURN"), require = 0)
    private void antimatter$pos(ClientboundPlayerPositionPacket p, CallbackInfo ci) {
        JoinProbe.position();
    }

    @Inject(method = "handleRespawn", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$respawn(ClientboundRespawnPacket p, CallbackInfo ci) {
        JoinProbe.respawnPacket();
    }

    @Inject(method = "handleUpdateRecipes", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$recipes(ClientboundUpdateRecipesPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.recipes");
    }

    @Inject(method = "handleUpdateRecipes", at = @At("RETURN"), require = 0)
    private void antimatter$recipesEnd(ClientboundUpdateRecipesPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.recipes.end");
    }

    @Inject(method = "handleUpdateAdvancementsPacket", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$adv(ClientboundUpdateAdvancementsPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.advancements");
    }

    @Inject(method = "handleUpdateAdvancementsPacket", at = @At("RETURN"), require = 0)
    private void antimatter$advEnd(ClientboundUpdateAdvancementsPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.advancements.end");
    }

    @Inject(method = "handleCommands", at = @At(value = "INVOKE", target = ENSURE, shift = At.Shift.AFTER), require = 0)
    private void antimatter$commands(ClientboundCommandsPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.commands");
    }

    @Inject(method = "handleCommands", at = @At("RETURN"), require = 0)
    private void antimatter$commandsEnd(ClientboundCommandsPacket p, CallbackInfo ci) {
        JoinProbe.mark("client.commands.end");
    }
}
