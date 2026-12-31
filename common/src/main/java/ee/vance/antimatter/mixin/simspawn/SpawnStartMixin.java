package ee.vance.antimatter.mixin.simspawn;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.sim.RandomPicks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** sim.spawnStart: a natural spawn that starts inside solid ground ends there, as the game's own first test says. */
@Mixin(NaturalSpawner.class)
public abstract class SpawnStartMixin {
    @Inject(method = "spawnCategoryForPosition(Lnet/minecraft/world/entity/MobCategory;Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/chunk/ChunkAccess;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/NaturalSpawner$SpawnPredicate;Lnet/minecraft/world/level/NaturalSpawner$AfterSpawnCallback;)V", at = @At("HEAD"), cancellable = true)
    private static void am$ground(MobCategory category, ServerLevel level, ChunkAccess chunk, BlockPos start, NaturalSpawner.SpawnPredicate test, NaturalSpawner.AfterSpawnCallback after, CallbackInfo ci) {
        if (Feature.SIM_SPAWN_START.on() && RandomPicks.solid(chunk, start)) ci.cancel();
    }
}
