package rip.antimatter.platform;

import java.util.Set;

/** Which mods are installed. This edition has no mod loader: nothing but Antimatter and maybe Antimatter Shaders. */
public final class Mods {
    private static final boolean SHADERS = Mods.class.getResource("/rip/antimatter/shaders/AmShaders.class") != null;

    private Mods() {
    }

    public static Set<String> ids() {
        return SHADERS ? Set.of("antimatter", "antimatter_shaders") : Set.of("antimatter");
    }
}
