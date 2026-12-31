package ee.vance.antimatter.boot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

/**
 * The game's own button click, for clicks on the early screens once the game's sound engine is up. Kept in a class of
 * its own that nothing loads before the first such click: InstantHome is loaded with the very first GL calls, before
 * Mixin has applied every config, and a vanilla sound class it pulled in then (the verifier loads the classes it checks
 * a call's argument against) could no longer be changed by mods (Fabric API's SoundInstanceMixin failed that way).
 */
final class GameClick {
    private GameClick() {
    }

    static void play() {
        Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }
}
