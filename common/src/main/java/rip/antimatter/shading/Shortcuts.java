package rip.antimatter.shading;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.GameSettings;
import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;

import java.util.Arrays;

/** Add normal configurable bindings only in the presence of the add-on. */
public final class Shortcuts {
    private static KeyBinding toggle, open, reload;
    private Shortcuts() {}

    public static void add(GameSettings settings) {
        // The first Forge options read precedes the discovery of normal mod jars. Do not initialise
        // the shader bridge here until the add-on is actually on the game's class path.
        if (settings.keyBindings == null || Shortcuts.class.getResource("/antimatter-addons/antimatter_shaders.properties") == null
                || !Shaders.installed()) return;
        if (toggle == null) {
            toggle = new KeyBinding("Toggle Shaders", Keyboard.KEY_K, "key.categories.misc");
            open = new KeyBinding("Shader Packs", Keyboard.KEY_O, "key.categories.misc");
            reload = new KeyBinding("Reload Shaders", Keyboard.KEY_R, "key.categories.misc");
        }
        for (KeyBinding key : settings.keyBindings) if (key == toggle) return;
        int n = settings.keyBindings.length;
        KeyBinding[] all = Arrays.copyOf(settings.keyBindings, n + 3);
        all[n] = toggle;
        all[n + 1] = open;
        all[n + 2] = reload;
        settings.keyBindings = all;
        KeyBinding.resetKeyBindingArrayAndHash();
    }

    public static void tick(Minecraft mc) {
        if (toggle == null) return;
        boolean game = mc.currentScreen == null && mc.theWorld != null;
        while (toggle.isPressed()) if (game) Shaders.toggle();
        while (reload.isPressed()) if (game) Shaders.change(true);
        while (open.isPressed()) if (game) {
            Object menu = Shaders.screen(null);
            if (menu instanceof GuiScreen) mc.displayGuiScreen((GuiScreen) menu);
        }
    }
}
