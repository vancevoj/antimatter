package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.early.Glow;
import rip.antimatter.early.Goal;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.time.Duration;

/** The lock behind a setting while Best Graphics is on: open, and it is adjusted; closed, and it stays as the player has set it. */
final class LockButton extends Button implements GlowUi.Own {
    private final String key;
    private AbstractWidget control;
    private Boolean shown;

    LockButton(String key, Runnable press) {
        super(0, 0, Goal.LOCK, 20, Component.empty(), b -> press.run(), DEFAULT_NARRATION);
        this.key = key;
        setTooltipDelay(Duration.ofMillis(420));
    }

    /** It stands right behind this control, and is reached right after it. */
    LockButton behind(AbstractWidget control, int place) {
        this.control = control;
        control.setTabOrderGroup(2 * place);
        setTabOrderGroup(2 * place + 1);
        setFocused(false);
        return this;
    }

    @Override
    public void setX(int x) {
        super.setX(control == null ? x : control.getX() + control.getWidth() + 1);
    }

    private boolean shut() {
        boolean shut = Goals.locked(key);
        if (shown == null || shown != shut) {
            shown = shut;
            setTooltip(Tooltip.create(Component.literal(Say.t(shut ? Goal.SHUT_HELP : Goal.OPEN_HELP))));
        }
        return shut;
    }

    @Override
    protected MutableComponent createNarrationMessage() {
        return Component.literal(Say.t((shut() ? "Locked: " : "Not locked: ") + (control == null ? key : control.getMessage().getString())));
    }

    @Override
    protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float partial) {
        boolean shut = shut();
        if (!GlowUi.on()) {   // the theme is off: the game's own button with the lock on it
            extractDefaultSprite(g);
            Glow.padlock(GlowUi.pen(g), getX() + 3, getY() + 5, shut ? 1 : 0, shut ? 1 : .6f);
        } else Glow.lock(GlowUi.pen(g), GlowUi.state(this), getX(), getY(), width, height, shut, GlowUi.hot(this));
        GlowUi.flush();
    }
}
