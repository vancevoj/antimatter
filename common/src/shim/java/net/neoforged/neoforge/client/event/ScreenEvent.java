package net.neoforged.neoforge.client.event;

public abstract class ScreenEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.client.gui.screens.Screen screen;
    public ScreenEvent(net.minecraft.client.gui.screens.Screen screen) { this.screen = screen; }
    public net.minecraft.client.gui.screens.Screen getScreen() { return screen; }
    public abstract static class Init extends ScreenEvent {
        protected Init(net.minecraft.client.gui.screens.Screen screen) { super(screen);  }
        public void addListener(net.minecraft.client.gui.components.events.GuiEventListener l) { ee.vance.antimatter.plain.PlainHooks.addWidget(getScreen(), l); }
        public java.util.List<net.minecraft.client.gui.components.events.GuiEventListener> getListenersList() { return new java.util.ArrayList<>(getScreen().children()); }
        public void removeListener(net.minecraft.client.gui.components.events.GuiEventListener l) { ee.vance.antimatter.plain.PlainHooks.removeWidget(getScreen(), l); }
        public static class Pre extends Init implements net.neoforged.bus.api.ICancellableEvent {
            public Pre(net.minecraft.client.gui.screens.Screen screen) { super(screen); }
        }
        public static class Post extends Init {
            public Post(net.minecraft.client.gui.screens.Screen screen) { super(screen); }
        }
    }
    public abstract static class Render extends ScreenEvent {
        private final net.minecraft.client.gui.GuiGraphics guiGraphics;
        private final int mouseX;
        private final int mouseY;
        private final float partialTick;
        protected Render(net.minecraft.client.gui.screens.Screen screen, net.minecraft.client.gui.GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) { super(screen); this.guiGraphics = guiGraphics; this.mouseX = mouseX; this.mouseY = mouseY; this.partialTick = partialTick; }
        public net.minecraft.client.gui.GuiGraphics getGuiGraphics() { return guiGraphics; }
        public int getMouseX() { return mouseX; }
        public int getMouseY() { return mouseY; }
        public float getPartialTick() { return partialTick; }
        public static class Pre extends Render implements net.neoforged.bus.api.ICancellableEvent {
            public Pre(net.minecraft.client.gui.screens.Screen screen, net.minecraft.client.gui.GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) { super(screen, guiGraphics, mouseX, mouseY, partialTick); }
        }
        public static class Post extends Render {
            public Post(net.minecraft.client.gui.screens.Screen screen, net.minecraft.client.gui.GuiGraphics guiGraphics, int mouseX, int mouseY, float partialTick) { super(screen, guiGraphics, mouseX, mouseY, partialTick); }
        }
    }
    public abstract static class MouseButtonPressed extends ScreenEvent {
        private final double mouseX;
        private final double mouseY;
        private final int button;
        protected MouseButtonPressed(net.minecraft.client.gui.screens.Screen screen, double mouseX, double mouseY, int button) { super(screen); this.mouseX = mouseX; this.mouseY = mouseY; this.button = button; }
        public double getMouseX() { return mouseX; }
        public double getMouseY() { return mouseY; }
        public int getButton() { return button; }
        public static class Pre extends MouseButtonPressed implements net.neoforged.bus.api.ICancellableEvent {
            public Pre(net.minecraft.client.gui.screens.Screen screen, double mouseX, double mouseY, int button) { super(screen, mouseX, mouseY, button); }
        }
        public static class Post extends MouseButtonPressed {
            public Post(net.minecraft.client.gui.screens.Screen screen, double mouseX, double mouseY, int button) { super(screen, mouseX, mouseY, button); }
        }
    }
    public abstract static class KeyPressed extends ScreenEvent {
        private final int keyCode;
        private final int scanCode;
        private final int modifiers;
        protected KeyPressed(net.minecraft.client.gui.screens.Screen screen, int keyCode, int scanCode, int modifiers) { super(screen); this.keyCode = keyCode; this.scanCode = scanCode; this.modifiers = modifiers; }
        public int getKeyCode() { return keyCode; }
        public int getScanCode() { return scanCode; }
        public int getModifiers() { return modifiers; }
        public static class Pre extends KeyPressed implements net.neoforged.bus.api.ICancellableEvent {
            public Pre(net.minecraft.client.gui.screens.Screen screen, int keyCode, int scanCode, int modifiers) { super(screen, keyCode, scanCode, modifiers); }
        }
        public static class Post extends KeyPressed {
            public Post(net.minecraft.client.gui.screens.Screen screen, int keyCode, int scanCode, int modifiers) { super(screen, keyCode, scanCode, modifiers); }
        }
    }
}
