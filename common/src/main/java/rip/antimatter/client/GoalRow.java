package rip.antimatter.client;

import rip.antimatter.early.Say;
import rip.antimatter.early.Glow;
import rip.antimatter.early.Goal;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** The presets, the first rows of Video Settings ({@link Goal}). */
final class GoalRow {
    private GoalRow() {
    }

    /** Rows for the list, three controls each. The buttons are as high as two rows. */
    static List<List<AbstractWidget>> rows(VideoList list, Runnable before, Runnable reopen) {
        Minecraft mc = Minecraft.getInstance();
        int height = Goal.height(list.rowHeight());
        List<AbstractWidget> buttons = new ArrayList<>(), lower = new ArrayList<>();
        for (String goal : Goal.ALL) {
            Big b = new Big(mc, goal, height, before, reopen);
            buttons.add(b);
            lower.add(new Lower(b, list));
        }
        Unlock unlock = new Unlock(mc, before, reopen);
        return List.of(buttons, lower, List.of(new Note(mc, unlock), unlock));
    }

    /** The line below the presets: what the chosen one does, and under Best Graphics how many settings are locked. */
    private static final class Note extends AbstractWidget {
        private final Minecraft mc;
        private final Unlock unlock;

        Note(Minecraft mc, Unlock unlock) {
            super(0, 0, 310, 20, Component.empty());
            this.mc = mc;
            this.unlock = unlock;
            active = false;
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
            int locks = Goals.graphics() ? Goals.locks() : -1;
            String s = Goal.line(Goals.chosen(mc), Math.max(0, locks));
            unlock.show(locks > 0);
            int room = locks > 0 ? width - unlock.getWidth() - 4 : width;
            if (GlowUi.on()) {
                Glow.note(GlowUi.pen(g), s, getX(), getY(), room, height, locks);
                GlowUi.flush();
            } else g.text(mc.font, Say.t(s), getX() + 1, getY() + 6, 0xFFA0A0A0);
        }

        @Override
        public net.minecraft.client.gui.ComponentPath nextFocusPath(net.minecraft.client.gui.navigation.FocusNavigationEvent e) {
            return null;
        }

        @Override
        public boolean isMouseOver(double mouseX, double mouseY) {
            return false;
        }

        @Override
        protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
        }
    }

    private static final class Unlock extends Button implements GlowUi.Own {
        Unlock(Minecraft mc, Runnable before, Runnable reopen) {
            super(0, 0, 60, 20, Component.literal(Say.t(Goal.UNLOCK_ALL)), b -> {
                before.run();
                Goals.unlockAll(mc);
                reopen.run();
            }, DEFAULT_NARRATION);
            visible = Goals.graphics() && Goals.locks() > 0;
            setTooltip(Tooltip.create(Component.literal(Say.t(Goal.UNLOCK_ALL_HELP))));
            setTooltipDelay(Duration.ofMillis(420));
        }

        void show(boolean on) {
            visible = on;
        }

        /** At the right end of the line, where a second control would begin in the middle. */
        @Override
        public void setX(int x) {
            super.setX(x + 150 - width);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float partial) {
            if (!GlowUi.on()) {
                extractDefaultSprite(g);
                extractDefaultLabel(g.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
                return;
            }
            Glow.word(GlowUi.pen(g), GlowUi.state(this), getX(), getY(), width, height, Goal.UNLOCK_ALL, GlowUi.hot(this));
            GlowUi.flush();
        }
    }

    /** A button over two rows of the list. A row gives the pointer only what lies in it, so the lower part is a control of its own ({@link Lower}). */
    private static final class Big extends Button implements GlowUi.Own {
        final String goal;
        final Supplier<String> chosen;

        Big(Minecraft mc, String goal, int height, Runnable before, Runnable reopen) {
            super(0, 0, Goal.width(goal), height, Component.literal(Say.t(Goal.name(goal))), b -> {
                before.run();
                Goals.choose(mc, goal);
                reopen.run();
            }, DEFAULT_NARRATION);
            this.goal = goal;
            chosen = () -> Goals.chosen(mc);
            setTooltip(Tooltip.create(Component.literal(Say.t(Goal.help(goal)))));
            setTooltipDelay(Duration.ofMillis(420));
        }

        /** A row puts its controls where wide ones would stand. */
        @Override
        public void setX(int x) {
            super.setX(x + Goal.shift(goal));
        }

        void at(int x, int y) {
            super.setX(x);
            setY(y);
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float partial) {
            boolean lit = goal.equals(chosen.get());
            if (!GlowUi.on()) {   // the theme is off: the game's own button, the chosen one with a white frame
                extractDefaultSprite(g);
                extractDefaultLabel(g.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
                if (lit) g.outline(getX(), getY(), width, height, -1);
                return;
            }
            Goal.button(GlowUi.pen(g), GlowUi.state(this), getX(), getY(), width, height, goal, lit, GlowUi.hot(this));
            GlowUi.flush();
        }
    }

    /** The part of a large button that lies in the next row. It only takes clicks, and draws the button when the row above has left the page. */
    private static final class Lower extends AbstractWidget {
        private final Big button;
        private final VideoList list;

        Lower(Big button, VideoList list) {
            super(0, 0, button.getWidth(), button.getHeight() - list.rowHeight(), Component.empty());
            this.button = button;
            this.list = list;
        }

        @Override
        public void setX(int x) {
            super.setX(x + Goal.shift(button.goal));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
            if (getY() >= list.getY()) return;
            button.at(getX(), getY() - list.rowHeight());
            button.extractRenderState(g, mx, my, partial);
        }

        @Override
        public void onClick(MouseButtonEvent event, boolean twice) {
            button.onPress(event);
        }

        @Override
        public net.minecraft.client.gui.ComponentPath nextFocusPath(net.minecraft.client.gui.navigation.FocusNavigationEvent e) {
            return null;
        }

        @Override
        protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput output) {
        }
    }
}
