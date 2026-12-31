package ee.vance.antimatter.client;

import ee.vance.antimatter.early.Glow;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;

/** A section title inside a settings page: never focused or clicked, read by the narrator as a title. */
final class SectionHeading extends AbstractWidget {
    SectionHeading(String text) {
        super(0, 0, 310, 20, Component.literal(text));
        active = false;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
        if (!GlowUi.on()) {
            g.text(Minecraft.getInstance().font, getMessage(), getX(), getY() + 7, -1);
            return;
        }
        Glow.heading(GlowUi.pen(g), getMessage().getString(), getX(), getY(), getWidth());
        GlowUi.flush();
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(NarratedElementType.TITLE, getMessage());
    }

    @Override
    public void playDownSound(SoundManager sounds) {
    }
}
