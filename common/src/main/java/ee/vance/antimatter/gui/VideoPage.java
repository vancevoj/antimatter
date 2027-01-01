package ee.vance.antimatter.gui;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.settings.GameSettings;
import ee.vance.antimatter.gl.GL;
import org.lwjgl.opengl.GL11;

abstract class VideoPage extends GuiScreen {
    static final String VERSION = "1.7.10";
    static final Object[] VIEW = {0, "View", GameSettings.Options.VIEW_BOBBING, GameSettings.Options.ADVANCED_OPENGL};
    static final Object[] QUALITY = {1, "Quality", GameSettings.Options.GRAPHICS, GameSettings.Options.RENDER_CLOUDS, GameSettings.Options.AMBIENT_OCCLUSION, GameSettings.Options.PARTICLES, GameSettings.Options.MIPMAP_LEVELS, GameSettings.Options.ANISOTROPIC_FILTERING};

    static boolean available(Feature f) { return f.available(); }

    static boolean available(GameSettings.Options o) {
        if (o == GameSettings.Options.ADVANCED_OPENGL) return OpenGlHelper.field_153197_d;
        return o != GameSettings.Options.ANISOTROPIC_FILTERING || OpenGlHelper.anisotropicFilteringSupported;
    }
    final GuiTextField makeSearch(int x) { return new GuiTextField(fontRendererObj, x, 5, 175, 16); }
    final ScaledResolution resolution() { return new ScaledResolution(mc, mc.displayWidth, mc.displayHeight); }
    static void white() {
        if (Feature.GL.on()) GL.glColor4f(1, 1, 1, 1);
        else GL11.glColor4f(1, 1, 1, 1);
    }

    final void dirt(int y0, int y1, int light) {
        Tessellator t = Tessellator.instance;
        mc.getTextureManager().bindTexture(optionsBackground);
        white();
        t.startDrawingQuads();
        t.setColorOpaque(light, light, light);
        t.addVertexWithUV(0, y1, 0, 0, y1 / 32F);
        t.addVertexWithUV(width, y1, 0, width / 32F, y1 / 32F);
        t.addVertexWithUV(width, y0, 0, width / 32F, y0 / 32F);
        t.addVertexWithUV(0, y0, 0, 0, y0 / 32F);
        t.draw();
    }
}
