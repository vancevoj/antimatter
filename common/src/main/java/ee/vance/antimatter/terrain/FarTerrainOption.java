package ee.vance.antimatter.terrain;

import com.mojang.serialization.Codec;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.early.HardwareDefaults;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * "Distant Terrain: Auto (Simplified) / Full / Simplified" in Video Settings (terrain.farTerrainMode, applies at once).
 * Auto is the default and is simplified on integrated graphics, full on discrete or unknown graphics. Choosing Auto or
 * Simplified also turns terrain.farTerrain back on when the config file had it off.
 */
public final class FarTerrainOption {
    public enum Mode {
        AUTO("auto"), FULL("full"), SIMPLIFIED("simplified");

        public final String id;

        Mode(String id) {
            this.id = id;
        }

        public static Mode of(String id) {
            for (Mode m : values()) {
                if (m.id.equals(id)) {
                    return m;
                }
            }
            return AUTO;
        }

        public Mode next() {
            return values()[(ordinal() + 1) % values().length];
        }
    }

    private static final Codec<Mode> CODEC = Codec.STRING.xmap(Mode::of, m -> m.id);

    private FarTerrainOption() {
    }

    /** The saved choice: Full while terrain.farTerrain is off in the config file. */
    public static Mode current() {
        return Config.fileValue(Feature.FAR_TERRAIN) ? Mode.of(Config.farTerrainMode) : Mode.FULL;
    }

    /** "Auto (Simplified)", "Auto (Full)", "Full" or "Simplified". */
    public static Component label(Mode value) {
        return switch (value) {
            case AUTO -> Component.translatable("antimatter.options.farTerrain.auto",
                    Component.translatable(FarTerrain.autoSimplified() ? "antimatter.options.farTerrain.simplified" : "antimatter.options.farTerrain.full"));
            case FULL -> Component.translatable("antimatter.options.farTerrain.full");
            case SIMPLIFIED -> Component.translatable("antimatter.options.farTerrain.simplified");
        };
    }

    public static String caption(Mode value) {
        return label(value).getString();
    }

    public static OptionInstance<Mode> option() {
        return new OptionInstance<>(
                "antimatter.options.farTerrain",
                OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.farTerrain.tooltip")),
                (caption, value) -> label(value),
                new OptionInstance.Enum<>(List.of(Mode.values()), CODEC),
                current(),
                FarTerrainOption::apply);
    }

    public static void apply(Mode value) {
        // a launch override (-Dantimatter.terrain.farTerrainMode) keeps the running value; the choice is saved for later
        if (!Config.overridden(HardwareDefaults.FAR_TERRAIN_MODE_KEY)) Config.farTerrainMode = value.id;
        Config.set(HardwareDefaults.FAR_TERRAIN_MODE_KEY, value.id);
        if (value != Mode.FULL && !Config.fileValue(Feature.FAR_TERRAIN)) {
            Config.setFeature(Feature.FAR_TERRAIN, true);
        }
    }
}
