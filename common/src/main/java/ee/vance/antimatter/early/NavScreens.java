package ee.vance.antimatter.early;

import java.util.List;

/** Option screens as the game last built them, with other mods' rows: not recorded on this version, the menus use Minecraft's own layout. */
final class NavScreens {
    record Item(int x, int y, int w, int h, String kind, boolean active, double value, String key, String text) {
        int xAt(int width, int recorded) {
            return x;
        }

        int yAt(int height, int recorded) {
            return y;
        }
    }

    final List<Item> options = List.of();
    final List<List<Item>> video = List.of();
    int guiW, guiH;

    private NavScreens() {
    }

    static NavScreens get() {
        return null;
    }

    boolean optionsPlaceable(int width, int height) {
        return false;
    }
}
