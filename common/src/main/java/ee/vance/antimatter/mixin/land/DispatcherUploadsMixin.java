package ee.vance.antimatter.mixin.land;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.StagingBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.modern.Uploads;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionMesh;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** terrain.uploads: the memory of the land and what is on its way there belong to {@link Uploads}. */
@Mixin(SectionRenderDispatcher.class)
public abstract class DispatcherUploadsMixin {
    /** The game's own buffers stay unused then: the smallest that its checks allow. */
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/StagingBuffer;create(Ljava/lang/String;Lcom/mojang/renderpearl/api/device/GpuDevice;I)Lcom/mojang/blaze3d/vertex/StagingBuffer;"))
    private StagingBuffer antimatter$small(String name, GpuDevice device, int size, Operation<StagingBuffer> game) {
        return game.call(name, device, Feature.TERRAIN_UPLOADS.on() ? size / 8 : size);
    }

    @Inject(method = "<init>", at = @At("RETURN"))
    private void antimatter$open(CallbackInfo ci) {
        if (!Feature.TERRAIN_UPLOADS.on()) return;
        try {
            ((SectionRenderDispatcher) (Object) this).antimatter$uploads = Uploads.open((SectionRenderDispatcher) (Object) this, RenderSystem.getDevice());
        } catch (Throwable t) {
            Uploads.now = null;
            Guard.fail(Feature.TERRAIN_UPLOADS, t);
        }
    }

    @Inject(method = "uploadTerrainBuffersToGpu", at = @At("HEAD"), cancellable = true)
    private void antimatter$drain(CallbackInfo ci) {
        Uploads u = ((SectionRenderDispatcher) (Object) this).antimatter$uploads;
        if (u == null) {
            Uploads.gameDrain(true);
            return;
        }
        try {
            u.drain(false);
        } catch (Throwable t) {
            Uploads.failed(t);
        }
        ci.cancel();
    }

    @Inject(method = "uploadTerrainBuffersToGpu", at = @At("RETURN"))
    private void antimatter$drained(CallbackInfo ci) {
        if (((SectionRenderDispatcher) (Object) this).antimatter$uploads == null) Uploads.gameDrain(false);
    }

    @Inject(method = "getRenderSectionSlice", at = @At("HEAD"), cancellable = true)
    private void antimatter$slice(SectionMesh mesh, ChunkSectionLayer layer, CallbackInfoReturnable<SectionRenderDispatcher.RenderSectionBufferSlice> ci) {
        Uploads u = ((SectionRenderDispatcher) (Object) this).antimatter$uploads;
        if (u != null) ci.setReturnValue(u.slice(mesh, layer));
    }

    @Inject(method = "dispose", at = @At("RETURN"))
    private void antimatter$close(CallbackInfo ci) {
        Uploads u = ((SectionRenderDispatcher) (Object) this).antimatter$uploads;
        if (u == null) return;
        try {
            u.close();
        } catch (Throwable t) {
            Guard.fail(Feature.TERRAIN_UPLOADS, t);
        }
    }
}
