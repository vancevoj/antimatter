package ee.vance.antimatter.mixin.gui;

import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.gui.IconAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Immediate draws (blits, tesselator users): queued icons first. draw() callers already bound their program. A capture
 * counts its draws here, where every immediate draw passes whoever submits it afterwards (vanilla's VertexBuffer or
 * the render core's arena, which never reaches VertexBuffer.draw).
 */
@Mixin(BufferUploader.class)
public abstract class BufferUploaderMixin {
    @Inject(method = "drawWithShader", at = @At("HEAD"))
    private static void antimatter$withShader(MeshData meshData, CallbackInfo ci) {
        if (IconAtlas.capturing) {
            IconAtlas.captureDraws++;
        }
        IconAtlas.safeFlush(false);
    }

    @Inject(method = "draw", at = @At("HEAD"))
    private static void antimatter$draw(MeshData meshData, CallbackInfo ci) {
        if (IconAtlas.capturing) {
            IconAtlas.captureDraws++;
        }
        IconAtlas.safeFlush(true);
    }
}
