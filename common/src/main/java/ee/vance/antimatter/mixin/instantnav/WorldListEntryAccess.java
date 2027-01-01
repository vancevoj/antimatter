package ee.vance.antimatter.mixin.instantnav;

import net.minecraft.client.gui.screens.worldselection.WorldSelectionList;
import net.minecraft.world.level.storage.LevelSummary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** A row's world, to find the one chosen in the early menu by its folder name. */
@Mixin(WorldSelectionList.WorldListEntry.class)
public interface WorldListEntryAccess {
    @Accessor("summary")
    LevelSummary antimatter$summary();
}
