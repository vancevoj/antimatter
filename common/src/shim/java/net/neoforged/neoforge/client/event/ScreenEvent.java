package net.neoforged.neoforge.client.event;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

public abstract class ScreenEvent extends net.neoforged.bus.api.Event {
    private final Screen screen;

    protected ScreenEvent(Screen screen) {
        this.screen = screen;
    }

    public Screen getScreen() {
        return screen;
    }

    public static final class Init {
        private Init() {
        }

        public static final class Post extends ScreenEvent {
            public Post(Screen screen) {
                super(screen);
            }

            public void addListener(GuiEventListener l) {
                ee.vance.antimatter.plain.PlainHooks.addWidget(getScreen(), l);
            }

            public void removeListener(GuiEventListener l) {
                ee.vance.antimatter.plain.PlainHooks.removeWidget(getScreen(), l);
            }

            public java.util.List<GuiEventListener> getListenersList() {
                return new java.util.ArrayList<>(getScreen().children());
            }
        }
    }

    public static final class Render {
        private Render() {
        }

        public static final class Post extends ScreenEvent {
            private final GuiGraphicsExtractor graphics;

            public Post(Screen screen, GuiGraphicsExtractor graphics) {
                super(screen);
                this.graphics = graphics;
            }

            public GuiGraphicsExtractor getGuiGraphics() {
                return graphics;
            }
        }
    }
}
