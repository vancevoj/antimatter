package rip.antimatter.mixin.hudbatch;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import rip.antimatter.core.Feature;
import rip.antimatter.modern.GuiPieces;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2fStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Pictures and rectangles that stand where they stood are used again (see {@link GuiPieces}). */
@Mixin(GuiGraphicsExtractor.class)
abstract class GuiPiecesMixin {
    @Shadow @Final private Matrix3x2fStack pose;
    @Shadow @Final private TextureAtlas guiSprites;
    @Shadow @Final private GuiRenderState guiRenderState;

    @WrapMethod(method = "blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V")
    private void antimatter$sprite(RenderPipeline pipeline, Identifier location, int x, int y, int w, int h, int color, Operation<Void> game) {
        GuiElementRenderState s = Feature.HUD_BATCH.on() && RenderSystem.isOnRenderThread() ? GuiPieces.sprite(guiSprites, pipeline, location, x, y, w, h, color, pose, ((GuiGraphicsExtractor) (Object) this).scissorStack.peek()) : null;
        if (s != null) guiRenderState.addGuiElement(s);
        else game.call(pipeline, location, x, y, w, h, color);
    }

    @WrapMethod(method = "innerFill")
    private void antimatter$fill(RenderPipeline pipeline, TextureSetup texture, int x0, int y0, int x1, int y1, int color, Integer color2, Operation<Void> game) {
        if (Feature.HUD_BATCH.on() && RenderSystem.isOnRenderThread() && texture == TextureSetup.noTexture()) guiRenderState.addGuiElement(GuiPieces.rectangle(pipeline, x0, y0, x1, y1, color, color2 != null ? color2 : color, pose, ((GuiGraphicsExtractor) (Object) this).scissorStack.peek()));
        else game.call(pipeline, texture, x0, y0, x1, y1, color, color2);
    }
}
