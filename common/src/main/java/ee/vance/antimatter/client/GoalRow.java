package ee.vance.antimatter.client;

import ee.vance.antimatter.early.Goal;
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

    /** Rows for the list, three controls each. In a low window the buttons are as high as one row, else as two. */
    static List<List<AbstractWidget>> rows(VideoList list, Runnable before, Runnable reopen) {
        Minecraft mc = Minecraft.getInstance();
        int height = list.low() ? list.rowHeight() - 1 : Goal.HEIGHT;
        List<AbstractWidget> buttons = new ArrayList<>(), lower = new ArrayList<>();
        for (String goal : Goal.ALL) {
            Big b = new Big(mc, goal, height, before, reopen);
            buttons.add(b);
            lower.add(new Lower(b, list));
        }
        return list.low() ? List.of(buttons) : List.of(buttons, lower);
    }

    /** A button over two rows of the list. A row gives the pointer only what lies in it, so the lower part is a control of its own ({@link Lower}). */
    private static final class Big extends Button implements GlowUi.Own {
        final String goal;
        final Supplier<String> chosen;

        Big(Minecraft mc, String goal, int height, Runnable before, Runnable reopen) {
            super(0, 0, Goal.width(goal), height, Component.literal(Goal.name(goal)), b -> {
                before.run();
                Goals.choose(mc, goal);
                reopen.run();
            }, DEFAULT_NARRATION);
            this.goal = goal;
            chosen = () -> Goals.chosen(mc);
            setTooltip(Tooltip.create(Component.literal(Goal.help(goal))));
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
        protected void extractContents(GuiGraphicsExtractor g) {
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
            super(0, 0, button.getWidth(), Goal.HEIGHT - Goal.ROW, Component.empty());
            this.button = button;
            this.list = list;
        }

        @Override
        public void setX(int x) {
            super.setX(x + Goal.shift(button.goal));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g) {
            if (getY() >= list.getY()) return;
            button.at(getX(), getY() - Goal.ROW);
            button.extractRenderState(g);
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
