package rip.antimatter.gui;

import rip.antimatter.early.MenuScreen;
import rip.antimatter.early.Nav;
import net.minecraft.client.gui.GuiScreen;

/** The game and the early window open the very same page. */
public final class VideoSettings extends MenuScreen {
    public VideoSettings(GuiScreen parent) { this(parent, null); }

    public VideoSettings(GuiScreen parent, Nav early) {
        super(parent, early);
    }
}
