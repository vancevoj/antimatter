package ee.vance.antimatter.mixin.samebytes;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.rendercore.SameBytes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.nio.ByteBuffer;

/**
 * render.sameBytes: an immediate (dynamic) vertex buffer that is asked to store exactly the bytes it already holds keeps
 * them instead of getting a fresh store with the same contents (the window blit sends the same 48 bytes every frame).
 */
@Mixin(value = VertexBuffer.class, remap = false)
public abstract class VertexBufferSameBytesMixin {
    @Shadow @Final private VertexBuffer.Usage usage;
    /** Only dynamic buffers get one, on their first upload: every section holds static buffers, so no memory per section. */
    @Unique private SameBytes antimatter$same;

    @WrapWithCondition(method = "uploadVertexBuffer", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;glBufferData(ILjava/nio/ByteBuffer;I)V"))
    private boolean antimatter$sameBytes(int target, ByteBuffer data, int glUsage) {
        if (this.usage != VertexBuffer.Usage.DYNAMIC) {
            return true;
        }
        SameBytes same = antimatter$same;
        if (same == null) {
            same = antimatter$same = new SameBytes();
        }
        return same.upload(true, data);
    }
}
