package ee.vance.antimatter.mixin.joinexit;

import ee.vance.antimatter.core.Feature;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** "Loading terrain" closes on the first frame after the player's section is there, not on the next client tick: the game's own check and close, in every frame. */
@Mixin(LevelLoadingScreen.class)
abstract class LevelLoadingExitMixin extends Screen {
    @Shadow private LevelLoadTracker loadTracker;

    protected LevelLoadingExitMixin(Component title) {
        super(title);
    }

    @Override
    public void update(DeltaTracker delta) {
        super.update(delta);
        if (!Feature.JOIN_EXIT.on()) return;
        loadTracker.tickClientLoad();
        if (loadTracker.isLevelReady()) onClose();
    }
}
