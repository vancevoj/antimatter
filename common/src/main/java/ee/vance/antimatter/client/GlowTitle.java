package ee.vance.antimatter.client;

import ee.vance.antimatter.early.Glow;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.network.chat.Component;

/** The name of the screen. It breathes while something waits for a restart. */
final class GlowTitle extends StringWidget {
    GlowTitle(int width, int height, Component text, Font font) {
        super(width, height, text, font);
    }

    @Override
    public void extractWidgetRenderState(GuiGraphicsExtractor g) {
        if (!GlowUi.on()) {   // the theme is off: the game's own words
            super.extractWidgetRenderState(g);
            return;
        }
        String s = getMessage().getString();
        Glow.title(GlowUi.pen(g), s, getX(), getY(), getWidth(), getHeight(), s.startsWith("*"));
        GlowUi.flush();
    }
}
