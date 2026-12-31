package ee.vance.antimatter.mixin.samemesh;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.SameMesh;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** chunks.sameMesh: a rebuild with the same result ends here (see {@link SameMesh}). */
@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$CompileTask")
abstract class CompileSameMixin {
    @Shadow @Final SectionRenderDispatcher.RenderSection this$1;
    @Shadow @Final private long startTimeNs;

    @Inject(method = "doTask", cancellable = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/TranslucencyPointOfView;of(Lnet/minecraft/world/phys/Vec3;J)Lnet/minecraft/client/renderer/chunk/TranslucencyPointOfView;"))
    private void antimatter$same(SectionBufferBuilderPack buffers, CallbackInfoReturnable<SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult> ci, @Local SectionCompiler.Results results) {
        if (!Feature.SAME_MESH.on()) return;
        results.antimatter$sum = SameMesh.sum(results);
        if (((SectionRenderDispatcher.RenderSection.SectionTask) (Object) this).isCancelled || !SameMesh.ends(this$1, results, startTimeNs)) return;
        results.release();
        // blocks that stood in for the section while it was built (a piston that has arrived) go, as with a new mesh
        Minecraft.getInstance().levelRenderer.removeTransientBlocksInSection(this$1.getSectionNode(), startTimeNs);
        ci.setReturnValue(SectionRenderDispatcher.RenderSection.SectionTask.SectionTaskResult.SUCCESSFUL);
    }

    /** Nothing in it: shown from here, without an upload. The empty mesh does not know when its build began, so it is asked here. */
    @WrapOperation(method = "doTask", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;setSectionMesh(Lnet/minecraft/client/renderer/chunk/SectionMesh;)Lnet/minecraft/client/renderer/chunk/SectionMesh;"))
    private SectionMesh antimatter$empty(SectionRenderDispatcher.RenderSection section, SectionMesh mesh, Operation<SectionMesh> original) {
        if (!Feature.SAME_MESH.on()) return original.call(section, mesh);
        synchronized (section) {
            return SameMesh.may(section, startTimeNs) ? original.call(section, mesh) : mesh;
        }
    }
}
