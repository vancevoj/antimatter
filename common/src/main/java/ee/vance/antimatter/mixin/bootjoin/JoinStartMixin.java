package ee.vance.antimatter.mixin.bootjoin;

import ee.vance.antimatter.boot.JoinGate;
import net.minecraft.client.Minecraft;
import net.minecraft.server.WorldStem;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.storage.LevelStorageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Singleplayer join started (the integrated server is about to start): the loading screens get the "still loading" line. */
@Mixin(Minecraft.class)
public abstract class JoinStartMixin {
    @Inject(method = "doWorldLoad", at = @At("HEAD"))
    private void antimatter$joinStart(LevelStorageSource.LevelStorageAccess access, PackRepository packs, WorldStem stem, boolean newWorld, CallbackInfo ci) {
        JoinGate.joinStarted("singleplayer " + access.getLevelId());
    }
}
