package ee.vance.antimatter.mixin.hudbatch;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.gui.IconBatch;
import ee.vance.antimatter.hud.SpriteBatch;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** HUD sprite blits (position and texture) queued instead of drawn one by one (see {@link SpriteBatch}). */
@Mixin(GuiGraphics.class)
public abstract class GuiGraphicsBatchMixin {
    @Shadow @Final private PoseStack pose;

    @Inject(method = "innerBlit(Lnet/minecraft/resources/ResourceLocation;IIIIIFFFF)V", at = @At("HEAD"), cancellable = true)
    private void antimatter$queueSprite(ResourceLocation texture, int x1, int x2, int y1, int y2, int z, float u0, float u1, float v0, float v1,
                                        CallbackInfo ci) {
        if (!SpriteBatch.active()) {
            return;
        }
        try {
            // icons queued earlier draw first: the two queues never hold work at the same time
            if (IconBatch.pending()) {
                IconBatch.flush(false);
            }
            // vanilla's own state calls, in vanilla's order (a different texture or shader draws the queue first)
            RenderSystem.setShaderTexture(0, texture);
            RenderSystem.setShader(GameRenderer::getPositionTexShader);
            SpriteBatch.add(this.pose.last().pose(), x1, x2, y1, y2, z, u0, u1, v0, v1);
            ci.cancel();
        } catch (Throwable t) {
            Guard.fail(Feature.HUD_BATCH, t);
        }
    }
}
