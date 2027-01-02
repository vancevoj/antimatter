package rip.antimatter.discord;

import rip.antimatter.bench.BenchGame;
import rip.antimatter.core.Feature;
import rip.antimatter.core.Log;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.lang.management.ManagementFactory;

/**
 * Discord shows that somebody plays with Antimatter. Off until the player turns it on. It speaks with the Discord program on the same
 * computer only, and says no more than: in the menus, alone or on a server (never which one), the version of the game and since when.
 */
public final class Discord {
    /** The number of Antimatter's application at Discord, which gives the line its name and picture. Public, as with every game. */
    static final String APPLICATION = System.getProperty("antimatter.discord.application", "1588750258643664949");
    private static final long AGAIN = 20_000, ALIVE = 60_000, CALM = 4_000;
    private static final Object BELL = new Object();
    private static final long SINCE = System.currentTimeMillis();

    private static volatile Presence wanted;
    private static Thread thread;
    private static int ticks;

    private Discord() {
    }

    /** Whether it can be reached on this system. */
    public static boolean there() {
        return DiscordPipe.there();
    }

    /** Client tick. */
    public static void tick() {
        if (++ticks % 20 != 0 || !Feature.DISCORD.on() && thread == null) return;
        if (!Feature.DISCORD.on() || APPLICATION.isEmpty() || !there()) {
            wanted = null;
            ring();
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        Presence now = new Presence(mc.theWorld == null ? Presence.MENUS : mc.getIntegratedServer() != null ? Presence.ALONE : Presence.TOGETHER, BenchGame.version(), SINCE);
        if (now.same(wanted)) return;
        wanted = now;
        if (thread == null) {
            thread = new Thread(Discord::run, "Antimatter Discord");
            thread.setDaemon(true);
            thread.start();
        } else ring();
    }

    private static void ring() {
        synchronized (BELL) {
            BELL.notifyAll();
        }
    }

    private static void rest(long ms, Presence unless) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        synchronized (BELL) {
            for (long left = ms; left > 0 && (unless == null ? wanted != null : unless.same(wanted)); left = end - System.currentTimeMillis()) BELL.wait(left);
        }
    }

    private static long process() {
        try {
            return Long.parseLong(ManagementFactory.getRuntimeMXBean().getName().split("@")[0]);
        } catch (NumberFormatException unknown) {
            return 0;
        }
    }

    private static void run() {
        boolean said = false;
        try {
            while (true) {
                if (wanted == null) {
                    synchronized (BELL) {
                        while (wanted == null) BELL.wait();
                    }
                }
                try (DiscordPipe pipe = DiscordPipe.open(DiscordPipe.places(), APPLICATION)) {
                    while (true) {
                        Presence p = wanted;
                        if (p == null) break; // closing takes the line away
                        pipe.show(p, process());
                        Thread.sleep(CALM); // Discord takes five changes in twenty seconds
                        rest(ALIVE, p);
                    }
                } catch (IOException | RuntimeException | LinkageError notThere) {
                    if (!said) Log.info("Discord does not answer: " + notThere.getMessage());
                    said = true;
                    rest(AGAIN, null);
                }
            }
        } catch (InterruptedException end) {
            Thread.currentThread().interrupt();
        }
    }
}
