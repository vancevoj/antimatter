package ee.vance.antimatter.client;

import com.mojang.serialization.Codec;
import ee.vance.antimatter.core.Config;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * "Upscale Sharpening: Auto (50%) / Off / 25% / 50% / 75% / 100%" in Video Settings, under Render Scale. Applies at
 * once to the plain world and to shader packs; it only acts while the render scale is under 100 percent.
 */
public final class SharpenOption {
    public enum Mode {
        AUTO("auto"), OFF("off"), P25("25"), P50("50"), P75("75"), P100("100");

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

    private SharpenOption() {
    }

    public static OptionInstance<Mode> option() {
        Component tooltip = Component.translatable("antimatter.options.sharpen.tooltip");
        return new OptionInstance<>(
                "antimatter.options.sharpen",
                OptionInstance.cachedConstantTooltip(tooltip),
                (caption, value) -> switch (value) {
                    case OFF -> Component.translatable("antimatter.options.sharpen.off");
                    case AUTO -> Component.translatable("antimatter.options.sharpen.auto",
                            Component.literal(Math.round(ee.vance.antimatter.scale.Sharpen.AUTO * 100f) + "%"));
                    default -> Component.literal(value.id + "%");
                },
                new OptionInstance.Enum<>(List.of(Mode.values()), CODEC),
                Mode.of(Config.sharpenMode),
                SharpenOption::apply);
    }

    static void apply(Mode value) {
        // a launch override (-Dantimatter.render.upscaleSharpening) keeps the running value; the choice is saved for later
        if (!Config.overridden(Config.SHARPEN_KEY)) Config.sharpenMode = value.id;
        Config.set(Config.SHARPEN_KEY, value.id);
    }
}
