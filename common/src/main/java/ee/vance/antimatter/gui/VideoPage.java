package ee.vance.antimatter.gui;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;

abstract class VideoPage extends GuiScreen {
    static final String VERSION = "1.8.9";
    static final Object[] VIEW = {0, "View", GameSettings.Options.VIEW_BOBBING, GameSettings.Options.USE_VBO};
    static final Object[] QUALITY = {1, "Quality", GameSettings.Options.GRAPHICS, GameSettings.Options.RENDER_CLOUDS, GameSettings.Options.AMBIENT_OCCLUSION, GameSettings.Options.ENTITY_SHADOWS, GameSettings.Options.PARTICLES, GameSettings.Options.MIPMAP_LEVELS, GameSettings.Options.BLOCK_ALTERNATIVES};

    static boolean available(Feature f) { return true; }
    static boolean available(GameSettings.Options o) { return o != GameSettings.Options.USE_VBO || OpenGlHelper.vboSupported; }
    final GuiTextField makeSearch(int x) { return new GuiTextField(0, fontRendererObj, x, 5, 175, 16); }
    final ScaledResolution resolution() { return new ScaledResolution(mc); }
    static void white() { GlStateManager.color(1, 1, 1, 1); }

    final void dirt(int y0, int y1, int light) {
        Tessellator t = Tessellator.getInstance();
        WorldRenderer b = t.getWorldRenderer();
        mc.getTextureManager().bindTexture(optionsBackground);
        white();
        b.begin(7, DefaultVertexFormats.POSITION_TEX_COLOR);
        b.pos(0, y1, 0).tex(0, y1 / 32F).color(light, light, light, 255).endVertex();
        b.pos(width, y1, 0).tex(width / 32F, y1 / 32F).color(light, light, light, 255).endVertex();
        b.pos(width, y0, 0).tex(width / 32F, y0 / 32F).color(light, light, light, 255).endVertex();
        b.pos(0, y0, 0).tex(0, y0 / 32F).color(light, light, light, 255).endVertex();
        t.draw();
    }
}
