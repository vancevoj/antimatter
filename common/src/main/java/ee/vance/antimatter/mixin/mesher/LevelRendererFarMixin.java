package ee.vance.antimatter.mixin.mesher;

import ee.vance.antimatter.terrain.FarTerrain;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** terrain.farTerrain: before vanilla schedules dirty visible sections, sections that crossed the far distance are marked. */
@Mixin(LevelRenderer.class)
abstract class LevelRendererFarMixin {
    @Shadow
    @Final
    private ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections;
    @Shadow
    private ClientLevel level;
    @Shadow
    private SectionRenderDispatcher sectionRenderDispatcher;

    @Inject(method = "compileSections", at = @At("HEAD"))
    private void antimatter$farTerrain(Camera camera, CallbackInfo ci) {
        try {
            FarTerrain.scan(visibleSections, sectionRenderDispatcher, level, camera);
        } catch (Throwable t) {
            ee.vance.antimatter.core.Guard.fail(ee.vance.antimatter.core.Feature.FAR_TERRAIN, t);
        }
    }
}
