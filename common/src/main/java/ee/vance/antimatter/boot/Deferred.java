package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;

import java.util.ArrayList;
import java.util.List;

/**
 * Two-phase first load: reach the title screen when what it needs is loaded, finish the rest in the background.
 *
 * <p>Early group (title screen needs): NeoForge mod loading, branding, language, textures, sounds, splashes,
 * fonts, grass and foliage colours, GUI sprites, core shaders, GPU warnlist, regional notices. Exact vanilla
 * classes only, and only after {@link MixinScan} found no foreign mixin in them that reads deferred state.
 * Everything else, including every mod listener, is late.
 *
 * <p>While the late group is pending: world loads wait in the vanilla loading loop, server connections and
 * screens that are not vanilla menus wait behind a short "finishing load" screen, resource reloads queue up,
 * and item, block and entity draws are skipped. When the late group fails, a full vanilla reload runs.
 */
public final class Deferred {
    private static double earlyDoneS = -1;
    private static double lateDoneS = -1;

    private Deferred() {
    }

    public static float progress() {
        return 1f;
    }

    // ---------------------------------------------------------------- classification

    // ---------------------------------------------------------------- creation

    // ---------------------------------------------------------------- per frame

    // ---------------------------------------------------------------- gates

    public static List<String> report() {
        List<String> out = new ArrayList<>();
        if (!Feature.BOOT_SPLIT.on() && earlyDoneS < 0) {
            out.add("Two-phase load: off" + (Guard.failed(Feature.BOOT_SPLIT) ? " (failed this session)" : ""));
            return out;
        }
        if (earlyDoneS < 0) {
            out.add("Two-phase load: not used this session");
            return out;
        }
        out.add(String.format("Two-phase load: title screen at %.2f s, %s", earlyDoneS,
                String.format("everything loaded at %.2f s", lateDoneS)));
        return out;
    }
}
