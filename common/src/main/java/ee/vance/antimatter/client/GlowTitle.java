package ee.vance.antimatter.client;

import ee.vance.antimatter.early.Glow;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.network.chat.Component;

/** The name of the screen. It breathes while something waits for a restart. */
final class GlowTitle extends StringWidget {
    GlowTitle(int width, int height, Component text, Font font) {
        super(width, height, text, font);
    }

    @Override
    public void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (!GlowUi.on()) {   // the theme is off: the game's own words
            super.renderWidget(g, mouseX, mouseY, partialTick);
            return;
        }
        String s = getMessage().getString();
        Glow.title(GlowUi.pen(g, 0), s, getX(), getY(), getWidth(), getHeight(), s.startsWith("*"));
        g.flush();
    }
}
