package ee.vance.antimatter.mixin.instantnav;

import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.ServerSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The server list of the real Multiplayer screen, to select the server chosen in the early menu. */
@Mixin(JoinMultiplayerScreen.class)
public interface JoinMultiplayerScreenAccess {
    @Accessor("serverSelectionList")
    ServerSelectionList antimatter$servers();
}
