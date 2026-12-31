package ee.vance.antimatter.client;

import com.mojang.serialization.Codec;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.early.HardwareDefaults;
import ee.vance.antimatter.machine.Machine;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

/**
 * "Fast Rendering: Auto / Off / 67% / 58% / 50%" on the Advanced page, shown with the shader pack add-on, which draws the
 * packs, and only where it is faster ({@link HardwareDefaults#fastFits}). The add-on reads the active pack again when the choice asks for that.
 */
public final class FastRenderingOption {
    private static Supplier<Component> note = () -> null;

    private FastRenderingOption() {
    }

    /** The add-on says why the setting changes nothing right now, or null. */
    public static void registerNote(Supplier<Component> why) {
        note = why;
    }

    /** The add-on is installed and this computer gets faster with it. */
    static boolean there() {
        return HardwareDefaults.fastFits(Machine.gpuKind) && SettingsScreen.shaderPacksInstalled() && offered(SettingsScreen.packsSource());
    }

    private static Boolean offered;

    /** An add-on from before Fast Rendering draws its packs as ever: with it the row would change nothing. */
    private static boolean offered(Class<?> addOn) {
        Boolean known = offered;
        if (known == null) {
            ClassLoader loader = addOn.getClassLoader();
            offered = known = loader != null && loader.getResource(HardwareDefaults.FAST_CLASS) != null;
        }
        return known;
    }

    public static OptionInstance<String> option() {
        Component why = note.get();
        return new OptionInstance<>(
                "antimatter.options.fastRendering",
                OptionInstance.cachedConstantTooltip(why != null ? why : Component.translatable("antimatter.options.fastRendering.tooltip")),
                (caption, value) -> switch (value) {
                    case "off" -> Component.translatable("antimatter.options.fastRendering.off");
                    case "auto" -> Component.translatable("antimatter.options.fastRendering.auto");
                    default -> Component.literal(value + "%");
                },
                new OptionInstance.Enum<>(HardwareDefaults.FAST_MODES, Codec.STRING),
                Config.fastRendering,
                FastRenderingOption::apply);
    }

    static void apply(String value) {
        if (!HardwareDefaults.FAST_MODES.contains(value)) return;
        if (!Config.overridden(HardwareDefaults.FAST_KEY)) Config.fastRendering = value;
        Config.set(HardwareDefaults.FAST_KEY, value);
    }
}
