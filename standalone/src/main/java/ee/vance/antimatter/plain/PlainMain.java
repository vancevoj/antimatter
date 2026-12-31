package ee.vance.antimatter.plain;

import ee.vance.antimatter.boot.BootClock;
import ee.vance.antimatter.core.Config;
import ee.vance.antimatter.core.Feature;
import net.neoforged.fml.loading.FMLPaths;
import net.minecraft.server.packs.VanillaPackResourcesBuilder;

import java.nio.file.Files;
import java.nio.file.Path;

/** Starts the prepared game. The launcher calls this instead of Minecraft's own main class, with the same arguments. */
public final class PlainMain {
    private PlainMain() {
    }

    public static void main(String[] args) throws Exception {
        for (int i = 0; i + 1 < args.length; i++) {
            if (!args[i].equals("--gameDir")) continue;
            try {
                Plain.gameDir(Path.of(args[i + 1]));
            } catch (java.nio.file.InvalidPathException lost) {
                // Windows turns letters outside its own code page into question marks. The game is started inside this folder anyway.
            }
        }
        Files.createDirectories(FMLPaths.CONFIGDIR.get());
        Config.load(FMLPaths.CONFIGDIR.get());
        ee.vance.antimatter.core.Solo.decide(ee.vance.antimatter.platform.Mods.ids());
        Feature.snapshotStart();
        if (!Baked.current() && Repatch.start(args)) return;
        Baked.apply();
        BootClock.mark("main");
        VanillaPackResourcesBuilder.developmentConfig = b -> b.exposeNamespace("antimatter", "antimatter_shaders");
        net.minecraft.client.main.Main.main(args);
    }
}
