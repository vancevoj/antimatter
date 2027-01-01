package ee.vance.antimatter.mixin.instantnav;

import net.minecraft.client.gui.screens.worldselection.SelectWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The world list of the real Singleplayer screen, to select the world chosen in the early menu. */
@Mixin(SelectWorldScreen.class)
public interface SelectWorldScreenAccess {
    @Accessor("list")
    WorldSelectionList antimatter$list();
}
