package ee.vance.antimatter.mixin.lane;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.resource.GraphicsResourceAllocator;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import ee.vance.antimatter.lane.Lane;
import ee.vance.antimatter.lane.LaneHolders;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.state.GameRenderState;
import net.minecraft.client.renderer.state.OptionsRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.ChunkLoadingRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.renderer.state.level.TransientBlockRenderState;
import net.minecraft.gizmos.SimpleGizmoCollector;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/** The world's renderer: what it draws from, and what the game thread gives it while it draws. */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererLaneMixin implements LaneHolders.Draw {
    @Shadow @Final @Mutable private LevelRenderState levelRenderState;
    @Shadow @Final @Mutable private OptionsRenderState optionsRenderState;
    @Shadow @Final private SectionOcclusionGraph sectionOcclusionGraph;

    @Override
    public void antimatter$drawFrom(GameRenderState s) {
        levelRenderState = s.levelRenderState;
        optionsRenderState = s.optionsRenderState;
    }

    @ModifyReturnValue(method = "visibleSections", at = @At("RETURN"))
    private ObjectArrayList<RenderSection> antimatter$visible(ObjectArrayList<RenderSection> own) {
        return Lane.visible(own);
    }

    @ModifyReturnValue(method = "nearbyVisibleSections", at = @At("RETURN"))
    private ObjectArrayList<RenderSection> antimatter$near(ObjectArrayList<RenderSection> own) {
        return Lane.near(own);
    }

    @ModifyExpressionValue(method = {"scheduleTranslucentSectionResort", "extractSectionDrawGroups"}, at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, target = "Lnet/minecraft/client/renderer/LevelRenderer;visibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> antimatter$visibleDrawn(ObjectArrayList<RenderSection> own) {
        return Lane.visible(own);
    }

    @ModifyExpressionValue(method = "scheduleTranslucentSectionResort", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, target = "Lnet/minecraft/client/renderer/LevelRenderer;nearbyVisibleSections:Lit/unimi/dsi/fastutil/objects/ObjectArrayList;"))
    private ObjectArrayList<RenderSection> antimatter$nearDrawn(ObjectArrayList<RenderSection> own) {
        return Lane.near(own);
    }

    @Inject(method = "clearVisibleSections", at = @At("HEAD"))
    private void antimatter$picked(CallbackInfo ci) {
        Lane.picked();
    }

    @Inject(method = {"resetLevelRenderData", "invalidateCompiledGeometry", "resize", "close"}, at = @At("HEAD"))
    private void antimatter$join(CallbackInfo ci) {
        Lane.join();
    }

    @Inject(method = "addMainThreadGizmos", at = @At("HEAD"), cancellable = true)
    private void antimatter$gizmos(List<SimpleGizmoCollector.GizmoInstance> list, CallbackInfo ci) {
        if (Lane.keep(list)) ci.cancel();
    }

    @Inject(method = "addTransientBlock", at = @At("HEAD"), cancellable = true)
    private void antimatter$block(long at, TransientBlockRenderState state, CallbackInfo ci) {
        if (Lane.keep(state)) ci.cancel();
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;<init>()V"))
    private void antimatter$features(GraphicsResourceAllocator a, boolean outline, CameraRenderState camera, GpuBufferSlice fog, boolean depth, CallbackInfo ci) {
        Lane.reached(Lane.FEATURES);
    }

    @Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;addMainPass(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Z)V"))
    private void antimatter$lists(GraphicsResourceAllocator a, boolean outline, CameraRenderState camera, GpuBufferSlice fog, boolean depth, CallbackInfo ci) {
        Lane.reached(Lane.LISTS);
    }

    @Inject(method = "prepareTranslucents", at = @At("RETURN"))
    private void antimatter$rain(CallbackInfo ci) {
        Lane.reached(Lane.RAIN);
    }

    /** What happens on the game thread when the player's section is there. */
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Ljava/lang/Runnable;run()V"))
    private void antimatter$later(Runnable r, Operation<Void> original) {
        Lane.later(() -> original.call(r));
    }

    /** The game thread asks for the sections in view meanwhile. */
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/SectionOcclusionGraph;update(Lnet/minecraft/client/renderer/state/level/CameraRenderState;ILnet/minecraft/client/renderer/state/level/ChunkLoadingRenderState;)V"))
    private void antimatter$graph(SectionOcclusionGraph graph, CameraRenderState camera, int fov, ChunkLoadingRenderState chunks, Operation<Void> original) {
        synchronized (graph) {
            original.call(graph, camera, fov, chunks);
        }
    }

    @ModifyReturnValue(method = "expectedChunks", at = @At("RETURN"))
    private LongCollection antimatter$expected(LongCollection live) {
        return Lane.expected(sectionOcclusionGraph, live);
    }
}
