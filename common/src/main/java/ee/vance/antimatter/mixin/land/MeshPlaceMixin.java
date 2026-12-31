package ee.vance.antimatter.mixin.land;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.modern.Uploads;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.ByteBuffer;

/** A layer that a builder wrote straight into the land's memory has no bytes of its own. */
@Mixin(MeshData.class)
public abstract class MeshPlaceMixin {
    @Shadow private ByteBufferBuilder.Result indexBuffer;

    @Inject(method = "vertexBuffer", at = @At("HEAD"))
    private void antimatter$none(CallbackInfoReturnable<ByteBuffer> ci) {
        if (((MeshData) (Object) this).antimatter$place != null) throw new IllegalStateException("This layer was written straight into the land's memory and cannot be read (MeshData.antimatter$place)");
    }

    /** Given up before a section took it: a place that is shown stays. */
    @Inject(method = "close", at = @At("HEAD"), cancellable = true)
    private void antimatter$close(CallbackInfo ci) {
        Uploads.Place p = ((MeshData) (Object) this).antimatter$place;
        if (p == null) return;
        ci.cancel();
        if (!p.taken) p.cancel();
        if (indexBuffer != null) indexBuffer.close();
    }
}
