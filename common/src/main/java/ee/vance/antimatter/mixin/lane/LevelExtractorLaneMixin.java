package ee.vance.antimatter.mixin.lane;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.lane.Lane;
import ee.vance.antimatter.lane.LaneHolders;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** Reading the world while the frame before is still being drawn. */
@Mixin(value = LevelExtractor.class, priority = 900)
public abstract class LevelExtractorLaneMixin implements LaneHolders.Read {
    @Shadow @Final @Mutable private LevelRenderState levelRenderState;
    @Shadow private net.minecraft.client.multiplayer.ClientLevel level;

    @Override
    public void antimatter$readInto(GameRenderState s) {
        levelRenderState = s.levelRenderState;
    }

    /** From here on objects are read into that the picture before may still draw (particles of picked up items, the crowd's hands). */
    @Inject(method = "extractVisibleEntities", at = @At("HEAD"))
    private void antimatter$free(Camera camera, Frustum frustum, DeltaTracker delta, LevelRenderState output, CallbackInfo ci) {
        Lane.await(Lane.FEATURES);
    }

    /** The columns of rain and snow are kept in one set of arrays (WeatherColumns). */
    @Inject(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;weatherEffectRenderer()Lnet/minecraft/client/renderer/WeatherEffectRenderer;"))
    private void antimatter$rain(DeltaTracker delta, Camera camera, float partial, CallbackInfo ci) {
        if (level != null && level.getRainLevel(1) > 0) Lane.await(Lane.RAIN);
    }

    @WrapOperation(method = "applyFrustum", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;addSectionsInFrustum(Lnet/minecraft/client/renderer/culling/Frustum;Ljava/util/List;Ljava/util/List;)V"))
    private void antimatter$graph(SectionOcclusionGraph graph, Frustum frustum, List<RenderSection> visible, List<RenderSection> near, Operation<Void> original) {
        synchronized (graph) {
            original.call(graph, frustum, visible, near);
        }
    }

    /** The game empties and fills these sets again while the drawing half still reads them. */
    @ModifyExpressionValue(method = "extract", at = {
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;addedEmptySections()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;removedEmptySections()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;addedLoadedChunks()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;"),
            @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientChunkCache;removedLoadedChunks()Lit/unimi/dsi/fastutil/longs/LongOpenHashSet;")})
    private LongOpenHashSet antimatter$own(LongOpenHashSet live) {
        return Lane.copy(live);
    }
}
