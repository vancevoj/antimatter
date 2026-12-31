package ee.vance.antimatter.mixin.oled;

import ee.vance.antimatter.terrain.Oled;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The graph's own update events: after one, the next OLED scan walks the graph again (it may reach new sections). */
@Mixin(SectionOcclusionGraph.class)
abstract class OcclusionGraphOledMixin {
    @Inject(method = "onChunkLoaded", at = @At("HEAD"))
    private void antimatter$oledChunk(ChunkPos pos, CallbackInfo ci) {
        Oled.graphEvent();
    }

    @Inject(method = "onSectionCompiled", at = @At("HEAD"))
    private void antimatter$oledCompiled(SectionRenderDispatcher.RenderSection section, CallbackInfo ci) {
        Oled.graphEvent();
    }

    @Inject(method = "invalidate", at = @At("HEAD"))
    private void antimatter$oledInvalidate(CallbackInfo ci) {
        Oled.graphEvent();
    }
}
