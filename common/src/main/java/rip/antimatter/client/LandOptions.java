package rip.antimatter.client;

import rip.antimatter.early.Say;
import com.mojang.serialization.Codec;
import rip.antimatter.core.Config;
import rip.antimatter.land.Land;
import rip.antimatter.land.LandWish;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

/** What belongs to Distant Land in Video Settings, Display: how far, how fine, how fast it is built. All of it works at once. */
public final class LandOptions {
    private LandOptions() {
    }

    public static OptionInstance<Integer> distance() {
        return new OptionInstance<>("antimatter.options.landDistance", OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.landDistance.tooltip")),
                (caption, at) -> Options.genericValueLabel(caption, Component.literal(Say.t(chunks(at)))),
                new OptionInstance.IntRange(0, LandWish.DISTANCES.size() - 1), LandWish.index(Config.landDistance), at -> {
            Config.landDistance = LandWish.DISTANCES.get(at);
            Config.set(LandWish.DISTANCE, Integer.toString(Config.landDistance));
        });
    }

    private static String chunks(int at) {
        return at > 0 ? LandWish.DISTANCES.get(at) + " Chunks" : Land.showing() ? "Auto (" + LandWish.now() + ")" : "Auto";
    }

    public static OptionInstance<String> detail() {
        return choice("antimatter.options.landDetail", LandWish.DETAILS, Config.landDetail, v -> Config.set(LandWish.DETAIL, Config.landDetail = v));
    }

    public static OptionInstance<String> speed() {
        return choice("antimatter.options.landSpeed", LandWish.SPEEDS, Config.landSpeed, v -> Config.set(LandWish.SPEED, Config.landSpeed = v));
    }

    public static OptionInstance<Integer> fog() {
        return new OptionInstance<>("antimatter.options.landFog", OptionInstance.cachedConstantTooltip(Component.translatable("antimatter.options.landFog.tooltip")),
                (caption, at) -> Options.genericValueLabel(caption, at == 0 ? Component.translatable("options.off") : Component.literal(LandWish.FOGS.get(at) + "%")),
                new OptionInstance.IntRange(0, LandWish.FOGS.size() - 1), LandWish.fog(Config.landFog), at -> {
            Config.landFog = LandWish.FOGS.get(at);
            Config.set(LandWish.FOG, Integer.toString(Config.landFog));
        });
    }

    private static OptionInstance<String> choice(String key, List<String> values, String now, Consumer<String> take) {
        return new OptionInstance<>(key, OptionInstance.cachedConstantTooltip(Component.translatable(key + ".tooltip")), (caption, v) -> Component.literal(Say.t(Character.toUpperCase(v.charAt(0)) + v.substring(1))),
                new OptionInstance.Enum<>(values, Codec.STRING), values.contains(now) ? now : "auto", v -> take.accept(v)); // each version has a listener type of its own
    }
}
