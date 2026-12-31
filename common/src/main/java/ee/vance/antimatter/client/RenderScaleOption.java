package ee.vance.antimatter.client;

import com.mojang.serialization.Codec;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.scale.RenderScale;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * "Render Scale: Auto (100%) / Off / 90% / 75% / 66% / 50%" in Video Settings, under Graphics. Off turns render.scale
 * off (its hooks are left out from the next launch); any other value turns it on and applies at once when its hooks are
 * in, otherwise from the next launch.
 */
public final class RenderScaleOption {
    public enum Mode {
        OFF("off"), AUTO("auto"), P90("90"), P75("75"), P66("66"), P50("50");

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

    private RenderScaleOption() {
    }

    public static Mode current() {
        return Config.fileValue(Feature.RENDER_SCALE) ? Mode.of(Config.renderScaleMode) : Mode.OFF;
    }

    /**
     * "75%" or "Off": what Auto picks for the plain world on this device, or for the shader pack while one renders.
     * Adaptive Auto shows its live state, "100%" or the reduced value (with a pack "50%" or "40%").
     */
    static Component autoValue() {
        if (ee.vance.antimatter.api.ShaderBridge.packActive() && RenderScale.packAdaptiveOnDevice()) {
            // a shader pack renders: Auto's pack value, live while adaptive ("50%" or "40%")
            int q = RenderScale.auto(true);
            return q >= 100 ? Component.translatable("antimatter.options.renderScale.off") : Component.literal(q + "%");
        }
        int p = RenderScale.auto(false);
        if (RenderScale.adaptiveOnDevice()) return Component.literal(p + "%");
        return p >= 100 ? Component.translatable("antimatter.options.renderScale.off") : Component.literal(p + "%");
    }

    public static OptionInstance<Mode> option() {
        Component tooltip = Component.translatable("antimatter.options.renderScale.tooltip")
                .append("\n\n").append(Component.translatable("antimatter.options.renderScale.tooltip.auto"));
        if (RenderScale.adaptiveOnDevice()) {
            tooltip = tooltip.copy().append(" ").append(Component.translatable("antimatter.options.renderScale.tooltip.adaptive"));
        }
        if (RenderScale.packAdaptiveOnDevice()) {
            tooltip = tooltip.copy().append(" ").append(Component.translatable("antimatter.options.renderScale.tooltip.packAdaptive"));
        }
        return new OptionInstance<>(
                "antimatter.options.renderScale",
                OptionInstance.cachedConstantTooltip(tooltip),
                (caption, value) -> switch (value) {
                    case OFF -> Component.translatable("antimatter.options.renderScale.off");
                    case AUTO -> Component.translatable("antimatter.options.renderScale.auto", autoValue());
                    default -> Component.literal(value.id + "%");
                },
                new OptionInstance.Enum<>(List.of(Mode.values()), CODEC),
                current(),
                RenderScaleOption::apply);
    }

    static void apply(Mode value) {
        if (value != Mode.OFF) {
            // a launch override (-Dantimatter.render.scaleMode) keeps the running value; the choice is saved for later
            if (!Config.overridden(HardwareDefaults.SCALE_MODE_KEY)) Config.renderScaleMode = value.id;
            Config.set(HardwareDefaults.SCALE_MODE_KEY, value.id);
        }
        Config.setFeature(Feature.RENDER_SCALE, value != Mode.OFF);
    }
}
