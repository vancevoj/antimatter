package ee.vance.antimatter.mixin.oled;

import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import ee.vance.antimatter.terrain.Oled;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.concurrent.CompletableFuture;

/** Worker side: each section mesh is stamped with the eviction generation of the build that made it. */
@Mixin(SectionRenderDispatcher.class)
abstract class SectionDispatcherOledMixin {
    @Inject(method = "uploadSectionLayer", at = @At("HEAD"))
    private void antimatter$oledStamp(MeshData meshData, VertexBuffer vertexBuffer, CallbackInfoReturnable<CompletableFuture<Void>> cir) {
        Oled.stamp(meshData);
    }
}
