package rip.antimatter.mixin.base;

import rip.antimatter.core.Feature;
import net.minecraft.client.renderer.chunk.RenderChunk;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.vertex.*;

@Mixin(RenderChunk.class)
abstract class OnDemandBuffers {
    @Redirect(method="<init>",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/OpenGlHelper;useVbo()Z"))
    private boolean am$later() {
        return !Feature.JOIN_SECTION_BUFFERS.on() && OpenGlHelper.useVbo();
    }

    @Shadow @Final private VertexBuffer[] vertexBuffers;
    @Inject(method="getVertexBufferByLayer",at=@At("HEAD"))
    private void am$need(int layer,CallbackInfoReturnable<VertexBuffer> ci) {
        VertexBuffer[] layers = vertexBuffers;
        if (layers[layer]==null && OpenGlHelper.useVbo()) layers[layer]=new VertexBuffer(DefaultVertexFormats.BLOCK);
    }
}
