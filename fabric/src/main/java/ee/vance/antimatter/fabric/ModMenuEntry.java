package ee.vance.antimatter.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import ee.vance.antimatter.client.SettingsScreen;

/** The settings button in Mod Menu's list. Only Mod Menu loads this class. With Sodium installed it is the way to Antimatter's settings: the game's own Video Settings button leads to Sodium's page then. */
public final class ModMenuEntry implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return SettingsScreen::video;
    }
}
