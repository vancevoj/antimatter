package ee.vance.antimatter.plain.mixin;

import ee.vance.antimatter.client.F3;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.components.debug.DebugEntryFps;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Our group on F3 comes and goes with the game's own FPS line. */
@Mixin(DebugEntryFps.class)
abstract class DebugMixin {
    @Inject(method = "display", at = @At("RETURN"))
    private void antimatter$group(DebugScreenDisplayer out, Level level, LevelChunk client, LevelChunk server, CallbackInfo ci) {
        if (Feature.PROBE.on()) F3.show(out);
    }
}
