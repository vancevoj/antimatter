package ee.vance.antimatter.client;

import net.minecraft.client.gui.screens.Screen;

/** Video Settings exposes the screen it returns to (VideoSettingsScreenMixin), so it can be opened again fresh. */
public interface ParentScreen {
    Screen antimatter$lastScreen();

    static Screen of(Screen screen) {
        return screen instanceof ParentScreen p ? p.antimatter$lastScreen() : null;
    }
}
