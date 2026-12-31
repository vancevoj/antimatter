package ee.vance.antimatter.mixin.lightremesh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.light.LightRemesh;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.lighting.LevelLightEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Server light data on the client: equal sections are skipped, changed ones mark only the sections that read them. */
@Mixin(ClientPacketListener.class)
public abstract class ClientLightPacketMixin {
    @WrapOperation(method = "readSectionList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/lighting/LevelLightEngine;queueSectionData(Lnet/minecraft/world/level/LightLayer;Lnet/minecraft/core/SectionPos;Lnet/minecraft/world/level/chunk/DataLayer;)V"))
    private void antimatter$queue(LevelLightEngine engine, LightLayer layer, SectionPos pos, DataLayer data, Operation<Void> original) {
        if (!Feature.LIGHT_REMESH.on()) {
            ee.vance.antimatter.light.LightStats.packetSections++;
            original.call(engine, layer, pos, data);
        } else if (LightRemesh.beforeQueue(engine, layer, pos, data)) {
            original.call(engine, layer, pos, data);
        }
    }

    @WrapOperation(method = "readSectionList", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/multiplayer/ClientLevel;setSectionDirtyWithNeighbors(III)V"))
    private void antimatter$dirty(ClientLevel level, int x, int y, int z, Operation<Void> original) {
        if (!Feature.LIGHT_REMESH.on()) {
            ee.vance.antimatter.light.LightStats.packetMarksVanilla += 27;
            ee.vance.antimatter.light.LightStats.packetMarksOurs += 27;
            original.call(level, x, y, z);
        } else if (!LightRemesh.markDirty(x, y, z)) {
            original.call(level, x, y, z);
        }
    }
}
