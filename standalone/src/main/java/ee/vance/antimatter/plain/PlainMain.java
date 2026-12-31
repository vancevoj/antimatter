package ee.vance.antimatter.plain;

import ee.vance.antimatter.boot.BootClock;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.start.Start;
import ee.vance.antimatter.start.StartAhead;
import ee.vance.antimatter.start.StartLog;
import net.minecraft.server.packs.VanillaPackResourcesBuilder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Starts the prepared game. The launcher calls this instead of Minecraft's own main class, with the same arguments. */
public final class PlainMain {
    private PlainMain() {
    }

    public static void main(String[] args) throws Exception {
        StartLog.log("main");
        for (int i = 0; i + 1 < args.length; i++) if (args[i].equals("--gameDir")) Plain.gameDir(Path.of(args[i + 1]));
        Path config = Plain.gameDir().resolve("config"), jar = Plain.jarOf(PlainMain.class);
        Files.createDirectories(config);
        String same = StartAhead.fingerprint(config, jar);
        if (StartAhead.known(config, same)) {   // as at the last start: the window opens while the settings are read
            open(args, config, same, StartAhead.game(() -> {
                settings(config);
                if (!Baked.current()) ee.vance.antimatter.core.Log.warn("Some settings need new patches, they are applied with the next start");
                Baked.apply();
            }));
        } else {
            settings(config);
            if (!Baked.current() && Repatch.start(args)) return;
            Baked.apply();
            BootClock.mark("main");
            if (Feature.BOOT_INSTANT.on()) open(args, config, StartAhead.fingerprint(config, jar), StartAhead.game());
            else StartAhead.forget(config);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> StartAhead.note(config, Feature.BOOT_INSTANT.on() && Baked.fits() ? StartAhead.fingerprint(config, jar) : null), "Antimatter note"));
        net.minecraft.client.main.Main.main(args);
    }

    private static void settings(Path config) {
        Config.load(config);
        ee.vance.antimatter.core.Solo.decide(ee.vance.antimatter.platform.Mods.ids());
        Feature.snapshotStart();
        VanillaPackResourcesBuilder.developmentConfig = b -> b.exposeNamespace("antimatter", "antimatter_shaders");
    }

    private static void open(String[] args, Path config, String settings, List<Start.Work> work) {
        StartLog.log("opening");
        Start.begin(new Start.Plan(args, Plain.gameDir(), config, Plain.MINECRAFT, Plain.version(), null, false, List.of("Minecraft " + Plain.MINECRAFT + "{modded}"), List.of(), null, null, settings), work);
        BootClock.mark("early window");
    }
}
