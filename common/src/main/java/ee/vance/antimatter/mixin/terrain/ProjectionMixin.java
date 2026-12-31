package ee.vance.antimatter.mixin.terrain;

import ee.vance.antimatter.modern.View;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** The matrix the world is drawn with, sway and all. */
@Mixin(GameRenderer.class)
public abstract class ProjectionMixin {
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ProjectionMatrixBuffer;getBuffer(Lorg/joml/Matrix4f;)Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;"))
    private Matrix4f antimatter$projection(Matrix4f m) {
        View.projection(m);
        return m;
    }
}
