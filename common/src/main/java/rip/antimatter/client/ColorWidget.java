package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.core.Config;
import rip.antimatter.early.ColorRow;
import rip.antimatter.early.Tint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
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
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        row.draw(GlowUi.pen(g, 0), getX(), getY(), width, height, isHovered() ? mouseX - getX() : -1, mouseY - getY(), isFocused());
        g.flush();
    }

    /** Only where there is something to click. */
    @Override
    public void playDownSound(SoundManager sounds) {
    }

    @Override
    public void onClick(double mouseX, double mouseY) {
        if (row.click((float) mouseX - getX(), width)) super.playDownSound(Minecraft.getInstance().getSoundManager());
    }

    @Override
    public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused) row.leave();
    }

    @Override
    public boolean keyPressed(int key, int scan, int mods) {
        if (!isFocused()) return false;
        if (Screen.isPaste(key)) return row.paste(Minecraft.getInstance().keyboardHandler.getClipboard());
        if (Screen.isCopy(key)) {
            Minecraft.getInstance().keyboardHandler.setClipboard(row.copy());
            return true;
        }
        return row.key(key);
    }

    @Override
    public boolean charTyped(char letter, int mods) {
        return isFocused() && row.type(letter);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        output.add(net.minecraft.client.gui.narration.NarratedElementType.TITLE, Component.literal(Say.t(ColorRow.NAME + ": " + row.copy())));
    }
}
