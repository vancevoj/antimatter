package rip.antimatter.boot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/** The game's own button click for the early menus, once its sounds are up. A class of its own, so that no sound class is loaded before the first such click. */
public final class GameClick {
    private GameClick() {
    }

    public static void play() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0f));
    }
}
