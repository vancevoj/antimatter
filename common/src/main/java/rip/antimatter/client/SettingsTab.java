package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.early.Glow;
import rip.antimatter.early.GlowSigns;
import rip.antimatter.early.VideoTabs;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

/** Native keyboard and narration behavior with a connected tab strip. The last page has a small button of its own with only an icon. */
final class SettingsTab extends Button {
    @Override public void renderString(GuiGraphics g, net.minecraft.client.gui.Font font, int color) {
        if (!small) super.renderString(g, font, color);
    }
    private final boolean small;

    SettingsTab(String label, int width, Runnable action) {
        super(0, 0, width, 20, Component.literal(Say.t(label)), b -> action.run(), DEFAULT_NARRATION);
        small = width == VideoTabs.WIDTHS.get(VideoTabs.WIDTHS.size() - 1);
        if (small) {
            setTooltip(Tooltip.create(getMessage()));
            setTooltipDelay(420);
        }
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (small) {
            if (!GlowUi.on()) super.renderWidget(g, mouseX, mouseY, partialTick);
            Glow.sign(GlowUi.pen(g, 0), GlowUi.state(this), getX(), getY(), width, height, GlowSigns.of("page.advanced"), !active, GlowUi.hot(this));
            g.flush();
            return;
        }
        if (!GlowUi.on()) {   // the theme is off: the game's own button
            super.renderWidget(g, mouseX, mouseY, partialTick);
            return;
        }
        Glow.tab(GlowUi.pen(g, 0), GlowUi.state(this), getX(), getY(), width, getMessage().getString(), !active, GlowUi.hot(this));
        g.flush();
    }
}
