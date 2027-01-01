package ee.vance.antimatter.gui;

import ee.vance.antimatter.loop.FpsCap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.settings.GameSettings;

/** Max Framerate up to 1000. The game's own slider ends at 250. */
final class LimitSlider extends GuiButton {
    private boolean dragging;

    LimitSlider(Minecraft mc, int id) {
        super(id, 0, 0, 150, 20, "");
        displayString = mc.gameSettings.getKeyBinding(GameSettings.Options.FRAMERATE_LIMIT);
    }

    private void move(Minecraft mc, int x) {
        float at = Math.max(0, Math.min(1, (x - (xPosition + 4)) / (float) (width - 8)));
        mc.gameSettings.limitFramerate = FpsCap.value(1 + Math.round(at * (FpsCap.steps() - 1)));
        displayString = mc.gameSettings.getKeyBinding(GameSettings.Options.FRAMERATE_LIMIT);
    }

    @Override protected int getHoverState(boolean over) { return 0; }

    @Override protected void mouseDragged(Minecraft mc, int x, int y) {
        if (!visible) return;
        if (dragging) move(mc, x);
        int knob = xPosition + (FpsCap.step(mc.gameSettings.limitFramerate) - 1) * (width - 8) / (FpsCap.steps() - 1);
        mc.getTextureManager().bindTexture(buttonTextures);
        GlStateManager.color(1, 1, 1, 1);
        drawTexturedModalRect(knob, yPosition, 0, 66, 4, 20);
        drawTexturedModalRect(knob + 4, yPosition, 196, 66, 4, 20);
    }

    @Override public boolean mousePressed(Minecraft mc, int x, int y) {
        if (!super.mousePressed(mc, x, y)) return false;
        move(mc, x);
        return dragging = true;
    }

    @Override public void mouseReleased(int x, int y) { dragging = false; }
}
