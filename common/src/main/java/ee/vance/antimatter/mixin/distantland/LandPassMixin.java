package ee.vance.antimatter.mixin.distantland;

import com.mojang.renderpearl.api.commands.RenderPass;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.land.LandHooks;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Distant land is prepared before the main pass and drawn in it, between the real chunks and the creatures. */
@Mixin(LevelRenderer.class)
abstract class LandPassMixin {
    @Shadow @Final private LevelRenderState levelRenderState;
    @Shadow @Final private OptionsRenderState optionsRenderState;

    @Shadow
    public abstract ObjectArrayList<SectionRenderDispatcher.RenderSection> visibleSections();

    @Inject(method = "prepareTranslucents", at = @At("HEAD"), require = 0)
    private void antimatter$prepareLand(CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) LandHooks.prepare(levelRenderState.cameraRenderState, visibleSections(), optionsRenderState.renderDistance);
    }

    @Inject(method = "executeSolid", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeSolid(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"), require = 0)
    private void antimatter$land(ChunkSectionsToRender chunks, ChunkSectionsToRender.ImprovedFogTextures fog, FeatureRenderDispatcher.PreparedFrame features, RenderPass pass, boolean water, CallbackInfo ci) {
        if (Feature.DISTANT_LAND.on()) LandHooks.draw(pass);
    }
}
