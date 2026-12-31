package ee.vance.antimatter.mixin.samemesh;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.modern.SameMesh;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A section never goes back to a mesh whose build began earlier than that of the one it shows (see {@link SameMesh#ends}). */
@Mixin(value = SectionRenderDispatcher.RenderSection.class, priority = 900) // before lessgarbage.EmptyResetMixin, which ends reset() early
abstract class NewestMixin {
    @WrapMethod(method = "setSectionMesh")
    private SectionMesh antimatter$newest(SectionMesh mesh, Operation<SectionMesh> original) {
        if (!Feature.SAME_MESH.on() || !(mesh instanceof CompiledSectionMesh)) return original.call(mesh);
        synchronized (this) {
            // too late: the caller gets it back as the one to give up
            return SameMesh.may((SectionRenderDispatcher.RenderSection) (Object) this, mesh.getCompileTaskStartTime()) ? original.call(mesh) : mesh;
        }
    }

    @Inject(method = "reset", at = @At("HEAD"))
    private void antimatter$other(CallbackInfo ci) {
        synchronized (this) {
            ((SectionRenderDispatcher.RenderSection) (Object) this).antimatter$newest = Util.getNanos();
        }
    }
}
