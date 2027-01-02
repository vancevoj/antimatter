package rip.antimatter.mixin.distantland;

import rip.antimatter.land.Land;
import net.minecraft.client.Minecraft;
import net.minecraft.server.WorldStem;
import net.minecraft.world.level.gamerules.GameRules;
import java.util.Optional;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Remember the client save slot so two worlds with the same seed never share visited land. */
@Mixin(Minecraft.class)
abstract class LandSaveMixin {
    @Inject(method = "doWorldLoad", at = @At("HEAD"), require = 1)
    private void antimatter$save(LevelStorageSource.LevelStorageAccess access,
                                 PackRepository packs, WorldStem world, Optional<GameRules> rules, boolean fresh, CallbackInfo ci) {
        Land.opening(access.getLevelId());
    }
}
