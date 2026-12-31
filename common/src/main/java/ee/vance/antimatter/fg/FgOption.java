package ee.vance.antimatter.fg;

import com.mojang.serialization.Codec;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

import java.util.List;

/** "Frame Generation: Off / 2x / 4x" in Video Settings, on the Advanced tab: experimental, and its tooltip says so first. */
public final class FgOption {
    public enum Mode {
        OFF("off"), X2("2x"), X4("4x");

        public final String id;

        Mode(String id) {
            this.id = id;
        }

        static Mode of(String id) {
            for (Mode m : values()) {
                if (m.id.equals(id)) {
                    return m;
                }
            }
            return OFF;
        }
    }

    private static final Codec<Mode> CODEC = Codec.STRING.xmap(Mode::of, m -> m.id);

    private FgOption() {
    }

    static Mode current() {
        return Config.fileValue(Feature.FRAMEGEN) ? Mode.of(Config.framegenMode) : Mode.OFF;
    }

    /** Warning colour of Video Settings (the "Restart to apply" heading). */
    static final int WARNING = 0xFFDB8D;

    /** "Experimental." in the warning colour on its own line, then the description. */
    static Component tooltip() {
        return Component.empty()
                .append(Component.translatable("antimatter.options.frameGeneration.experimental")
                        .withStyle(s -> s.withColor(WARNING).withBold(true)))
                .append("\n")
                .append(Component.translatable("antimatter.options.frameGeneration.tooltip"));
    }

    public static OptionInstance<Mode> option() {
        return new OptionInstance<>(
                "antimatter.options.frameGeneration",
                OptionInstance.cachedConstantTooltip(tooltip()),
                (caption, value) -> Component.translatable("antimatter.options.frameGeneration." + value.id),
                new OptionInstance.Enum<>(List.of(Mode.values()), CODEC),
                current(),
                value -> {
                    if (value != Mode.OFF) {
                        Config.framegenMode = value.id;
                        Config.set("framegen.mode", value.id);
                    }
                    Config.setFeature(Feature.FRAMEGEN, value != Mode.OFF);
                });
    }
}
