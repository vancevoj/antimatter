package rip.antimatter.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.joml.Matrix3x2fc;

/** Rectangles with a colour for every corner, drawn as one piece. Never changed once it is made. */
public record GlowLight(float[] at, int[] argb, Matrix3x2fc pose, ScreenRectangle scissorArea, ScreenRectangle bounds) implements GuiElementRenderState {
    public static GlowLight of(float[] at, int[] argb, Matrix3x2fc pose, ScreenRectangle scissor) {
        float x0 = Float.MAX_VALUE, y0 = Float.MAX_VALUE, x1 = -Float.MAX_VALUE, y1 = -Float.MAX_VALUE;
        for (int i = 0; i < at.length; i += 4) {
            x0 = Math.min(x0, at[i]);
            y0 = Math.min(y0, at[i + 1]);
            x1 = Math.max(x1, at[i + 2]);
            y1 = Math.max(y1, at[i + 3]);
        }
        int left = (int) Math.floor(x0), top = (int) Math.floor(y0);
        ScreenRectangle all = new ScreenRectangle(left, top, (int) Math.ceil(x1) - left, (int) Math.ceil(y1) - top).transformMaxBounds(pose);
        return new GlowLight(at, argb, pose, scissor, scissor == null ? all : scissor.intersection(all));
    }

    @Override
    public void buildVertices(VertexConsumer v) {
        for (int i = 0; i < at.length; i += 4) {
            v.addVertexWith2DPose(pose, at[i], at[i + 1]).setColor(argb[i]);
            v.addVertexWith2DPose(pose, at[i], at[i + 3]).setColor(argb[i + 2]);
            v.addVertexWith2DPose(pose, at[i + 2], at[i + 3]).setColor(argb[i + 3]);
            v.addVertexWith2DPose(pose, at[i + 2], at[i + 1]).setColor(argb[i + 1]);
        }
    }

    @Override
    public RenderPipeline pipeline() {
        return net.minecraft.client.renderer.RenderPipelines.GUI;
    }

    @Override
    public TextureSetup textureSetup() {
        return TextureSetup.noTexture();
    }
}
