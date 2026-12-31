package ee.vance.antimatter.mixin.land;

import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.Uploads;
import ee.vance.antimatter.modern.WaterOrder;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.TranslucencyPointOfView;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** terrain.resortSkip: sorted again and the order is the one the graphics card has: nothing is written or sent. */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$ResortTransparencyTask")
public abstract class ResortTaskMixin {
    @Shadow @Final private CompiledSectionMesh compiledSectionMesh;
    @Shadow @Final SectionRenderDispatcher.RenderSection this$1;

    @Unique private WaterOrder.Turn antimatter$turn;

    @Inject(method = "doTask", at = @At("HEAD"), cancellable = true)
    private void antimatter$same(SectionBufferBuilderPack buffers, CallbackInfoReturnable<SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult> ci) {
        MeshData.SortState s = compiledSectionMesh.getTransparencyState();
        if (s == null) return;
        antimatter$turn = WaterOrder.begin(s);
        if (!Feature.TERRAIN_RESORT_SKIP.on() || ((SectionRenderDispatcher.RenderSection.SectionTask) (Object) this).isCancelled || compiledSectionMesh.isEmpty(ChunkSectionLayer.TRANSLUCENT)) return;
        Vec3 camera = ((Uploads.Section) this$1).antimatter$dispatcher().cameraPosition.get();
        long node = this$1.getSectionNode();
        if (!WaterOrder.at(SectionPos.of(node), camera).still(s, antimatter$turn)) return;
        compiledSectionMesh.setTranslucencyPointOfView(TranslucencyPointOfView.of(camera, node));
        antimatter$end(true);
        ci.setReturnValue(SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult.SUCCESSFUL);
    }

    @Inject(method = "doTask", at = @At("RETURN"))
    private void antimatter$over(SectionBufferBuilderPack buffers, CallbackInfoReturnable<SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult> ci) {
        antimatter$end(ci.getReturnValue() == SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult.SUCCESSFUL);
    }

    @Unique
    private void antimatter$end(boolean sent) {
        if (antimatter$turn == null) return;
        WaterOrder.end(compiledSectionMesh.getTransparencyState(), antimatter$turn, sent);
        antimatter$turn = null;
    }
}
