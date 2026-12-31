package ee.vance.antimatter.client;

import com.mojang.serialization.Codec;
import ee.vance.antimatter.api.ShaderBridge;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.scale.ShadowQuality;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * "Shadow Quality: Auto (50%) / Off / 75% / 50%" in Video Settings, under Render Scale, shown with the shader pack
 * add-on. Off keeps the pack's own shadow settings. The add-on builds the active pack again when the value changes.
 */
public final class ShadowQualityOption {
    public enum Mode {
        AUTO("auto"), OFF("off"), P75("75"), P50("50");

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
    }

    private static final Codec<Mode> CODEC = Codec.STRING.xmap(Mode::of, m -> m.id);

    private ShadowQualityOption() {
    }

    /** "50%" or "Off": what Auto picks on this device (the resolution; the distance cap goes with it). */
    static Component autoValue() {
        ShaderBridge.ShadowQuality q = ShadowQuality.current();
        return q.packValues() ? Component.translatable("antimatter.options.shadowQuality.off")
                : Component.literal(q.resolution() + "%");
    }

    public static OptionInstance<Mode> option() {
        Component tooltip = Component.translatable("antimatter.options.shadowQuality.tooltip")
                .append("\n\n").append(Component.translatable("antimatter.options.shadowQuality.tooltip.auto"));
        return new OptionInstance<>(
                "antimatter.options.shadowQuality",
                OptionInstance.cachedConstantTooltip(tooltip),
                (caption, value) -> switch (value) {
                    case OFF -> Component.translatable("antimatter.options.shadowQuality.off");
                    case AUTO -> Component.translatable("antimatter.options.shadowQuality.auto", autoValue());
                    default -> Component.literal(value.id + "%");
                },
                new OptionInstance.Enum<>(List.of(Mode.values()), CODEC),
                Mode.of(Config.shadowQualityMode),
                ShadowQualityOption::apply);
    }

    static void apply(Mode value) {
        // a launch override (-Dantimatter.shaders.shadowQuality) keeps the running value; the choice is saved for later
        if (!Config.overridden(HardwareDefaults.SHADOW_KEY)) Config.shadowQualityMode = value.id;
        Config.set(HardwareDefaults.SHADOW_KEY, value.id);
    }
}
