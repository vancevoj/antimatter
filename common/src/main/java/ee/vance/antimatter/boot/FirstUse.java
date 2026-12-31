package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.core.Solo;
import net.minecraft.client.Minecraft;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * join.prefetch: the first time a screen opens, a mob comes into view or a packet of a new kind arrives, Java reads,
 * checks and prepares the classes for it, on the game thread, in the middle of the frame. The first chat line alone takes a
 * tenth of a second that way. One thread in the background goes through a list of the classes a world, its screens and its
 * inhabitants need, as soon as the title screen is there; what is left when a world opens waits until that stands ({@link Settled}). Nothing of them runs early. Only without other mods: theirs may
 * expect to change a class when it is first asked for.
 */
public final class FirstUse {
    private static boolean started, called;
    private static volatile String said = "nothing yet";

    private FirstUse() {
    }

    /** Every client tick. */
    public static void tick() {
        if (started || !Feature.JOIN_PREFETCH.on()) return;
        Minecraft mc = Minecraft.getInstance();
        if (!called) {
            // Two calls into the window library that the first text field makes: Java builds the way there at the first call.
            called = true;
            try {
                mc.getWindow().getPixelDensity();
                mc.textInputManager().setTextInputArea(0, 0, 1, 1);
            } catch (Throwable t) {
                Log.info("First use: " + t);
            }
        }
        if (mc.gui.overlay() != null && mc.level == null) return; // still loading: the processor has better things to do
        started = true;
        if (!Solo.alone()) {
            said = "off next to other mods";
            return;
        }
        Thread t = new Thread(FirstUse::run, "Antimatter prefetch");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static void run() {
        long t = System.nanoTime(), since = t;
        int there = 0, not = 0;
        ClassLoader loader = FirstUse.class.getClassLoader();
        for (String name : names()) {
            since = Settled.pause(since, () -> false);
            try {
                // Asking for the constructors makes Java check and link the class, without running anything of it.
                Class.forName(name, false, loader).getDeclaredConstructors();
                there++;
            } catch (Throwable e) {
                not++;
            }
        }
        said = String.format(Locale.ROOT, "%d classes ready after %.0f ms on another core%s", there, (System.nanoTime() - t) / 1e6, not == 0 ? "" : ", " + not + " not here");
        Log.info("First use: " + said);
    }

    private static List<String> names() {
        try (InputStream in = FirstUse.class.getResourceAsStream("/antimatter/first-use.txt")) {
            if (in == null) return List.of();
            String[] before = {""};
            return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().map(l -> {
                // "N rest": the first N letters are those of the line before
                int s = l.indexOf(' ');
                return before[0] = before[0].substring(0, Integer.parseInt(l.substring(0, s))) + l.substring(s + 1);
            }).toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    public static String stats() {
        return "First use: " + (Feature.JOIN_PREFETCH.on() ? said : "off");
    }
}
