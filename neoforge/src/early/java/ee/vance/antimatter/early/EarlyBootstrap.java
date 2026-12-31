package ee.vance.antimatter.early;

import cpw.mods.modlauncher.Launcher;
import cpw.mods.modlauncher.api.IEnvironment;
import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.neoforgespi.earlywindow.GraphicsBootstrapper;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Runs before FML picks its early window. When the player left the window at FML's own ({@code fmlearlywindow}),
 * points the choice at {@link InstantWindow}, which wraps FML's window and only changes what it draws. The value is
 * changed in memory only; {@link InstantWindow#initialize} writes FML's own name back, so fml.toml never keeps ours and
 * removing Antimatter leaves FML exactly as it was.
 */
public final class EarlyBootstrap implements GraphicsBootstrapper {
    static final String FML_PROVIDER = "fmlearlywindow";
    private static final List<String> CLIENT_TARGETS = List.of("forgeclient", "forgeclientuserdev", "forgeclientdev");

    @Override
    public String name() {
        return "antimatter";
    }

    @Override
    public void bootstrap(String[] arguments) {
        String target = launchTarget(arguments);
        if (!CLIENT_TARGETS.contains(target)) {
            return; // a dedicated server or a data run: Antimatter is for the player's game only
        }
        // First: the relaunch on generational ZGC (returns unless it relaunches). Never throws.
        GcBoost.maybeRelaunch(arguments);
        // On G1 (no relaunch): room to grow, set in the running JVM. Never throws.
        G1Room.apply();
        // Before anything loads Mixin's classes. Never throws.
        MixinPatch.apply();
        try {
            Instant.boot(arguments);
            if (!Instant.enabled()) {
                Instant.log("instant home off by setting");
                return;
            }
            if (!FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL)) {
                // The pack turned FML's early window off (often for its own loading screen). Only a recording proven
                // for exactly this pack and window brings the window back early, for this launch only.
                String why = Instant.whyNotOverrideControl(arguments);
                if (why != null) {
                    Instant.log("instant home off: FML early window control is off in fml.toml (" + why + ")");
                    Instant.preloadForCheck();
                    return;
                }
                setInMemory("earlyWindowControl", Boolean.TRUE);
                Instant.controlOverridden = true;
                Instant.log("instant home: fml.toml turns the early window off, on for this launch (the home screen can be drawn from the game's own assets or a matching recording)");
            }
            String chosen = FMLConfig.getConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER);
            if (!FML_PROVIDER.equals(chosen) && !InstantWindow.NAME.equals(chosen)) {
                Instant.log("instant home off: fml.toml chooses early window '" + chosen + "'");
                Instant.preloadForCheck();
                return;
            }
            setInMemory("earlyWindowProvider", InstantWindow.NAME);
            Instant.selected = true;
            Instant.log("instant home: early window wrapped (FML's own window, home screen drawn in it)");
            Instant.preloadScene();
        } catch (Throwable t) {
            Instant.log("bootstrap failed, FML's window stays as it is: " + t);
        }
    }

    /** The launch target from the arguments (ModLauncher fills its environment only later). */
    private static String launchTarget(String[] arguments) {
        for (int i = 0; i + 1 < arguments.length; i++) {
            if (arguments[i].equals("--launchTarget")) {
                return arguments[i + 1];
            }
        }
        try {
            return Launcher.INSTANCE.environment().getProperty(IEnvironment.Keys.LAUNCHTARGET.get()).orElse("");
        } catch (Throwable t) {
            return "";
        }
    }

    /** Sets the provider choice without saving fml.toml (falls back to FML's own setter, which saves). */
    static void setInMemory(String key, Object value) {
        try {
            Field inst = FMLConfig.class.getDeclaredField("INSTANCE");
            inst.setAccessible(true);
            Field data = FMLConfig.class.getDeclaredField("configData");
            data.setAccessible(true);
            com.electronwill.nightconfig.core.Config cfg = (com.electronwill.nightconfig.core.Config) data.get(inst.get(null));
            cfg.set(key, value);
            if (value.equals(cfg.get(key))) {
                return;
            }
        } catch (Throwable ignored) {
            // fall through
        }
        FMLConfig.updateConfig(key.equals("earlyWindowControl") ? FMLConfig.ConfigValue.EARLY_WINDOW_CONTROL : FMLConfig.ConfigValue.EARLY_WINDOW_PROVIDER, value);
    }
}
