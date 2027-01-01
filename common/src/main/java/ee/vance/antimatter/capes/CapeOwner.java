package ee.vance.antimatter.capes;

import ee.vance.antimatter.core.Config;
import java.util.UUID;

/** The accounts that are known to have a cape. Kept on this computer only, under the start of the one-way hash that lookups use. */
public final class CapeOwner {
    private CapeOwner() {
    }

    public static boolean has(UUID id) {
        return id != null && id.version() == 4 && (" " + Config.capeOwners + " ").contains(" " + key(id) + " ");
    }

    public static void note(UUID id) {
        if (id == null || id.version() != 4 || has(id)) return;
        Config.capeOwners = (Config.capeOwners + " " + key(id)).strip();
        Config.set("cosmetics.capeOwners", Config.capeOwners);
    }

    private static String key(UUID id) {
        return CapeProtocol.designKey(id).substring(0, 16);
    }
}
