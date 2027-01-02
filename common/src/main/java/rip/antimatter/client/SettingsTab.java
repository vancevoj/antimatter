package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.early.Glow;
import rip.antimatter.early.GlowSigns;
import rip.antimatter.early.VideoTabs;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.time.Duration;

/** Native keyboard and narration behavior with a connected tab strip. The last page has a small button of its own with only an icon. */
final class SettingsTab extends Button {
    /** The game's own button for when the theme is off. Its field is open to NeoForge only. */
    private static final WidgetSprites PLAIN = new WidgetSprites(ResourceLocation.withDefaultNamespace("widget/button"), ResourceLocation.withDefaultNamespace("widget/button_disabled"),
            ResourceLocation.withDefaultNamespace("widget/button_highlighted"));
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
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (small) {
            if (!GlowUi.on()) g.blitSprite(PLAIN.get(active, isHoveredOrFocused()), getX(), getY(), width, height);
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
