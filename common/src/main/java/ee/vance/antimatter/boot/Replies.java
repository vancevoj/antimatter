package ee.vance.antimatter.boot;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.core.Solo;
import net.minecraft.client.GameLoadCookie;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.gui.screens.multiplayer.SafetyScreen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.util.Util;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * What Mojang's servers say about the player: may this account play online, is it banned, must it change its name. The game asks at the
 * very beginning and then stands still until the answers are there, once while it is put together and once before the title: a second on a
 * slow line, much longer when the servers do not answer.
 *
 * <p>The title does not wait for them any more. Nothing is allowed that the answers forbid: whatever leads online waits for them first
 * ({@link #may}), a notice about a ban or a name comes up as soon as it is known, and the buttons are set right then. All on the game thread.
 */
public final class Replies {
    private static final List<Runnable> AFTER = new ArrayList<>();
    private static boolean permissionsAsked;
    /** The title or the options were put up without the answers. */
    private static boolean owed, notices;

    private Replies() {
    }

    private static boolean on() {
        return Feature.BOOT_SPLIT.on() && Solo.alone();
    }

    private static boolean all(Minecraft mc) {
        return mc.userPropertiesFuture.isDone() && mc.profileFuture.isDone();
    }

    /** The account's permissions are not known yet, and whoever asks can go on without them for now. */
    public static boolean unknown(Minecraft mc) {
        return on() && !mc.userPropertiesFuture.isDone();
    }

    /** Done on the game thread, in this order, as soon as the permissions are known. */
    public static void later(Minecraft mc, Runnable r) {
        AFTER.add(r);
        if (permissionsAsked) return;
        permissionsAsked = true;
        mc.userPropertiesFuture.whenCompleteAsync((v, e) -> mc.execute(() -> {
            permissionsAsked = false;
            List<Runnable> now = List.copyOf(AFTER);
            AFTER.clear();
            for (Runnable x : now) x.run();
        }), Util.nonCriticalIoPool());   // from another thread even when the answer is there already: whoever asks is in the middle of something
    }

    /** The screens before the title (a ban, a name that has to change) come later. False: the game asks now, as always. */
    public static boolean noticesLater(Minecraft mc, @Nullable GameLoadCookie cookie) {
        if (!on() || all(mc) || mc.options.onboardAccessibility || cookie != null && cookie.quickPlayData().isEnabled()) return false;
        notices = true;
        owe(mc);
        return true;
    }

    /** Whether a button is drawn as usable while nobody knows yet. */
    public static boolean guess(Minecraft mc) {
        if (!on() || all(mc)) return false;
        owe(mc);
        return true;
    }

    private static void owe(Minecraft mc) {
        if (owed) return;
        owed = true;
        CompletableFuture.allOf(mc.userPropertiesFuture, mc.profileFuture).whenCompleteAsync((v, e) -> mc.execute(() -> answered(mc)), Util.nonCriticalIoPool());
    }

    private static void answered(Minecraft mc) {
        if (!owed) return;
        owed = false;
        Screen s = mc.gui.screen();
        if (s instanceof TitleScreen && !mc.allowsMultiplayer() || s instanceof OptionsScreen && !mc.allowsTelemetry()) s.rebuildWidgets();
        notices(mc);
    }

    /** Once a frame while something is still to be said: not in the middle of a world or on the way there. */
    static void notices(Minecraft mc) {
        if (!notices || owed || mc.gui.overlay() != null || mc.level != null || mc.getSingleplayerServer() != null) return;
        Screen back = mc.gui.screen();
        if (back == null || back instanceof ConnectScreen || !back.shouldCloseOnEsc() && !(back instanceof TitleScreen)) return;
        notices = false;
        List<Function<Runnable, Screen>> screens = new ArrayList<>();
        mc.gui.addInitialScreens(screens);
        if (screens.isEmpty()) return;
        Log.info("The account services have a notice for the player");
        Runnable next = () -> mc.gui.setScreen(back);
        for (Function<Runnable, Screen> f : screens.reversed()) {
            Screen n = f.apply(next);
            next = () -> mc.gui.setScreen(n);
        }
        next.run();
    }

    /** Before a screen opens. False: the account may not go there, which the title's buttons show from now on. */
    public static boolean may(Minecraft mc, @Nullable Screen next) {
        if (!owed || !(next instanceof JoinMultiplayerScreen || next instanceof SafetyScreen || next instanceof ConnectScreen || next != null && next.getClass().getName().startsWith("com.mojang.realmsclient."))) return true;
        long t = System.nanoTime();
        CompletableFuture.allOf(mc.userPropertiesFuture, mc.profileFuture).join();
        Log.info("Waited " + (System.nanoTime() - t) / 1_000_000 + " ms for the account services");
        return mc.allowsMultiplayer();
    }
}
