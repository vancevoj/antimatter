package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.early.Glow;
import rip.antimatter.early.GlowSigns;
import rip.antimatter.early.VideoTabs;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;

import java.time.Duration;

/** Native keyboard and narration behavior with a connected tab strip. The last page has a small button of its own with only an icon. */
final class SettingsTab extends Button implements GlowUi.Own {
    private final boolean small;

    SettingsTab(String label, int width, Runnable action) {
        super(0, 0, width, 20, Component.literal(Say.t(label)), b -> action.run(), DEFAULT_NARRATION);
        small = width == VideoTabs.WIDTHS.getLast();
        if (small) {
            setTooltip(Tooltip.create(getMessage()));
            setTooltipDelay(Duration.ofMillis(420));
        }
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float partial) {
        if (small) {
            if (!GlowUi.on()) extractDefaultSprite(g);
            Glow.sign(GlowUi.pen(g), GlowUi.state(this), getX(), getY(), width, height, GlowSigns.of("page.advanced"), !active, GlowUi.hot(this));
            GlowUi.flush();
            return;
        }
        if (!GlowUi.on()) {   // the theme is off: the game's own button
            extractDefaultSprite(g);
            extractDefaultLabel(g.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
            return;
        }
        Glow.tab(GlowUi.pen(g), GlowUi.state(this), getX(), getY(), width, getMessage().getString(), !active, GlowUi.hot(this));
        GlowUi.flush();
    }
}
