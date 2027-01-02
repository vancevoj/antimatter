package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.core.Config;
import rip.antimatter.early.ColorRow;
import rip.antimatter.early.Tint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.Component;

import java.time.Duration;

/** The color of the menus ({@link ColorRow}). */
final class ColorWidget extends AbstractWidget {
    private final ColorRow row = new ColorRow(ColorWidget::choose);

    ColorWidget() {
        super(0, 0, ColorRow.WIDTH, 20, Component.literal(Say.t(ColorRow.NAME)));
        setTooltip(Tooltip.create(Component.literal(Say.t(ColorRow.HELP))));
        setTooltipDelay(Duration.ofMillis(420));
    }

    /** It is seen at once, everywhere. */
    static void choose(int rgb) {
        if (rgb < 0 || rgb == Tint.get()) return;
        Tint.set(rgb);
        Config.set(Tint.KEY, Tint.name(rgb));
        Dark.forget();
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
        row.draw(GlowUi.pen(g), getX(), getY(), width, height, isHovered() ? mx - getX() : -1, my - getY(), isFocused());
        GlowUi.flush();
    }

    /** Minecraft has letters only for what asks for them. */
    private boolean answer(boolean done) {
        if (row.typing() != asked) Minecraft.getInstance().onTextInputFocusChange(this, asked = row.typing());
        return done;
    }

    private boolean asked;

    /** Only where there is something to click. */
    @Override
    public void playDownSound(SoundManager sounds) {
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean twice) {
        if (answer(row.click((float) event.x() - getX(), width))) super.playDownSound(Minecraft.getInstance().getSoundManager());
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused) row.leave();
        answer(true);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!isFocused()) return false;
        if (event.isPaste()) return answer(row.paste(Minecraft.getInstance().keyboardHandler.getClipboard()));
        if (event.isCopy()) {
            Minecraft.getInstance().keyboardHandler.setClipboard(row.copy());
            return true;
        }
        return answer(row.key(event.key()));
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return isFocused() && answer(row.type(event.codepoint()));
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE, Component.literal(Say.t(ColorRow.NAME + ": " + row.copy())));
    }
}
