package ee.vance.antimatter.plain;

import ee.vance.antimatter.core.*;

import java.nio.file.Paths;

/** Starts the finished game of the edition without a mod loader. The launcher calls this instead of Minecraft's own main class, with the same arguments. */
public final class PlainMain {
    private PlainMain() {
    }

    public static void main(String[] args) throws Exception {
        String dir = ".";
        for (int i = 0; i + 1 < args.length; i++) if (args[i].equals("--gameDir")) dir = args[i + 1];
        Config.load(Paths.get(dir, "config"));
        if (!Repatch.fits() && Repatch.start(args, dir)) return;
        net.minecraft.client.main.Main.main(args);
    }
}
