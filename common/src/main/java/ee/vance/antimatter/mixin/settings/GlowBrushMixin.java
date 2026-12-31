package ee.vance.antimatter.mixin.settings;

import ee.vance.antimatter.client.GlowUi;
import ee.vance.antimatter.client.GlowLight;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Many small rectangles go into the picture of a frame as one piece. */
@Mixin(GuiGraphicsExtractor.class)
abstract class GlowBrushMixin implements GlowUi.Brush {
    @Shadow @Final private GuiRenderState guiRenderState;
    @Shadow @Final private Matrix3x2fStack pose;
    @Shadow @Final private GuiGraphicsExtractor.ScissorStack scissorStack;

    @Override
    public void antimatter$light(float[] at, int[] argb) {
        guiRenderState.addGuiElement(GlowLight.of(at, argb, new Matrix3x2f(pose), scissorStack.peek()));
    }
}
