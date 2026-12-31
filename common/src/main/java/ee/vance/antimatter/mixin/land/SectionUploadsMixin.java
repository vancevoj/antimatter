package ee.vance.antimatter.mixin.land;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.UberGpuBuffer;
import ee.vance.antimatter.modern.Uploads;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.CompiledSectionMesh;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteBuffer;

/** terrain.uploads: a finished layer goes to {@link Uploads} without the lock that all builders share. */
@Mixin(value = SectionRenderDispatcher.RenderSection.class, priority = 900) // before lessgarbage.EmptyResetMixin, which ends reset() early
public abstract class SectionUploadsMixin implements Uploads.Section {
    @Shadow @Final SectionRenderDispatcher this$0;

    @Override
    public SectionRenderDispatcher antimatter$dispatcher() {
        return this$0;
    }

    @Inject(method = "addSectionBuffersToUberBuffer", at = @At("HEAD"), cancellable = true)
    private void antimatter$add(ChunkSectionLayer layer, CompiledSectionMesh mesh, ByteBuffer faces, ByteBuffer order, CallbackInfoReturnable<Boolean> ci) {
        Uploads u = this$0.antimatter$uploads;
        if (u == null) return;
        try {
            ci.setReturnValue(u.add((SectionRenderDispatcher.RenderSection) (Object) this, layer, mesh, faces, order));
        } catch (Throwable t) {
            Uploads.failed(t);
            ci.setReturnValue(true);
        }
    }

    @WrapOperation(method = "addSectionBuffersToUberBuffer", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/UberGpuBuffer;addAllocation(Ljava/lang/Object;Lcom/mojang/blaze3d/vertex/UberGpuBuffer$UploadCallback;Ljava/nio/ByteBuffer;)Z"))
    private boolean antimatter$clock(UberGpuBuffer<?> buffer, Object key, UberGpuBuffer.UploadCallback<?> done, ByteBuffer data, Operation<Boolean> game) {
        long t = Uploads.clock();
        int size = data.remaining();
        boolean ok = game.call(buffer, key, done, data);
        Uploads.gameAdd(Uploads.clock() - t, ok ? size : 0);
        return ok;
    }

    @Inject(method = "releaseSectionMesh", at = @At("HEAD"), cancellable = true)
    private void antimatter$release(SectionMesh mesh, CallbackInfo ci) {
        Uploads u = this$0.antimatter$uploads;
        if (u == null) return;
        mesh.close();
        u.release(mesh);
        ci.cancel();
    }

    /** What was begun for the old place of this section is not wanted any more. */
    @Inject(method = "reset", at = @At("HEAD"))
    private void antimatter$reset(CallbackInfo ci) {
        SectionRenderDispatcher.RenderSection s = (SectionRenderDispatcher.RenderSection) (Object) this;
        synchronized (s) {
            s.antimatter$since = Util.getNanos();
        }
    }
}
