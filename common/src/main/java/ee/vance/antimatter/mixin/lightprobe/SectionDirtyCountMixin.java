package ee.vance.antimatter.mixin.lightprobe;

import ee.vance.antimatter.light.LightStats;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Counts section remesh marks (every cause). */
@Mixin(net.minecraft.client.renderer.extract.LevelExtractor.class)
public abstract class SectionDirtyCountMixin {
    @Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
    private void antimatter$count(int x, int y, int z, boolean mainThread, CallbackInfo ci) {
        if (!ee.vance.antimatter.light.ClientLight.countsMarks()) { // with the client light hooks, they count (once per mark)
            LightStats.dirtyMarks++;
            LightStats.abDirty();
        }
    }
}
