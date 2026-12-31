package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import ee.vance.antimatter.client.LoadingLook;
import ee.vance.antimatter.early.GlowLoading;
import ee.vance.antimatter.early.Instant;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.earlydisplay.DisplayWindow;
import net.neoforged.neoforge.client.loading.NeoForgeLoadingOverlay;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** The same in NeoForge's loading screen at the start, which shows the picture of the window before the game. */
@Mixin(NeoForgeLoadingOverlay.class)
abstract class NeoLoadingLookMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private float currentProgress;
    @Unique private GlowLoading antimatter$look;
    @Unique private float antimatter$from;

    @Unique
    private static boolean antimatter$on() {
        return LoadingLook.on() && LoadingLook.on(NeoForgeLoadingOverlay.class);
    }

    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lnet/neoforged/fml/earlydisplay/DisplayWindow;render(I)V"))
    private void antimatter$early(DisplayWindow window, int alpha, Operation<Void> op) {
        if (!antimatter$on()) op.call(window, alpha);
    }

    /** First the edges in one colour, then the picture of the early window: both are one here. The screen's place is that of the window, from below, and its alpha is set. */
    @WrapOperation(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/BufferUploader;drawWithShader(Lcom/mojang/blaze3d/vertex/MeshData;)V"))
    private void antimatter$star(MeshData mesh, Operation<Void> op) {
        if (!antimatter$on()) {
            op.call(mesh);
            return;
        }
        boolean picture = mesh.drawState().format() == DefaultVertexFormat.POSITION_TEX_COLOR;
        mesh.close();
        if (!picture || Instant.showing()) return;   // or the home screen lies over it
        if (antimatter$look == null) {
            antimatter$look = Instant.loading();
            if (antimatter$look == null) antimatter$look = new GlowLoading();
            antimatter$from = antimatter$look.shown();
        }
        int w = minecraft.getWindow().getWidth(), h = minecraft.getWindow().getHeight();
        LoadingLook.draw(antimatter$look, minecraft.renderBuffers().bufferSource(), new Matrix4f().translation(0, h, 0).scale(1, -1, 1), 1, w, h,
                antimatter$from + (1 - antimatter$from) * currentProgress, 1, true);
    }
}
