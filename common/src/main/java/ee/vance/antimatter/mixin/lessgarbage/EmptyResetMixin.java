package ee.vance.antimatter.mixin.lessgarbage;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicReference;

/** A section of nothing but air gives nothing back when it moves: no lock, no search for its meshes in six tables. */
@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class EmptyResetMixin {
    @Shadow @Final public AtomicReference<SectionMesh> sectionMesh;
    @Shadow private long uploadedTime;

    @Shadow
    private void cancelTasks() {
        throw new AssertionError();
    }

    @Inject(method = "reset", at = @At("HEAD"), cancellable = true)
    private void antimatter$empty(CallbackInfo ci) {
        SectionMesh mesh = sectionMesh.get();
        if (mesh != CompiledSectionMesh.EMPTY && mesh != CompiledSectionMesh.UNCOMPILED || !Feature.FRAME_GARBAGE.on()) return;
        cancelTasks();
        if (!sectionMesh.compareAndSet(mesh, CompiledSectionMesh.UNCOMPILED)) return; // finished in this moment: the game's way
        uploadedTime = 0;
        ci.cancel();
    }
}
