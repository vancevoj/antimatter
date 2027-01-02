package rip.antimatter.mixin.menu;

import rip.antimatter.early.MenuRoutes;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiSelectWorld;
import net.minecraft.world.storage.SaveFormatComparator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.List;

@Mixin(GuiSelectWorld.class)
abstract class WorldSelection implements MenuRoutes.Worlds {
    @Shadow private List<SaveFormatComparator> field_146639_s;
    @Shadow private int selectedIndex;
    @Shadow private GuiButton selectButton, renameButton, deleteButton, recreateButton;

    @Override public boolean am$select(String folder) {
        if (field_146639_s == null) return false;
        for (int i = 0; i < field_146639_s.size(); i++) {
            if (!folder.equals(field_146639_s.get(i).getFileName())) continue;
            selectedIndex = i;
            selectButton.enabled = renameButton.enabled = deleteButton.enabled = recreateButton.enabled = true;
            return true;
        }
        return false;
    }
}
