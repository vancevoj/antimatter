package rip.antimatter.plain;

import rip.antimatter.core.*;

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
        int width = 854, height = 480;
        for (int i = 0; i + 1 < args.length; i++) {
            try {
                if (args[i].equals("--width")) width = Integer.parseInt(args[i + 1]);
                if (args[i].equals("--height")) height = Integer.parseInt(args[i + 1]);
            } catch (NumberFormatException invalid) { /* the launcher handles invalid values */ }
        }
        rip.antimatter.early.EarlyClick.configure(java.util.Collections.emptyMap(), java.util.Arrays.asList(args));
        rip.antimatter.early.Instant.start(false, width, height, java.util.Arrays.asList(args).contains("--fullscreen"));
        rip.antimatter.early.ClassWarmup.start(null);
        net.minecraft.client.main.Main.main(args);
    }
}
