package ee.vance.antimatter.join;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import net.minecraft.util.Crypt;

import java.security.KeyPair;
import java.util.concurrent.CompletableFuture;

/**
 * join.keyPair: the server's key pair, made ahead.
 *
 * <p>Every server start (each world opened in single player, each dedicated start) makes a fresh 1024 bit RSA key pair
 * on the server thread before the level loads: 0.1 to 0.2 s the first time in a session (cold big number code), 10 to
 * 50 ms after. Here one is made on a low priority daemon thread from mod construction on, and the start takes it (waiting
 * for it if still running), then the next one is started for the next start. Each start still gets its own fresh pair from
 * the same generator; a failed or missing one falls back to vanilla's call, which then fails as vanilla's does.
 */
public final class KeyPairs {
    private static CompletableFuture<KeyPair> next;
    private static Boolean foreign;
    /** Lab counters. */
    public static int taken;
    public static int waited;

    private KeyPairs() {
    }

    /** Starts making the next pair unless one is already on the way. */
    public static synchronized void prefetch() {
        try {
            if (next != null || !usable()) {
                return;
            }
            CompletableFuture<KeyPair> f = new CompletableFuture<>();
            Thread t = new Thread(() -> {
                try {
                    f.complete(Crypt.generateKeyPair());
                } catch (Throwable e) {
                    f.completeExceptionally(e);
                }
            }, "Antimatter key pair");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            next = f;
            t.start();
        } catch (Throwable e) {
            Guard.fail(Feature.JOIN_KEYPAIR, e);
        }
    }

    private static boolean usable() {
        if (!Feature.JOIN_KEYPAIR.on()) {
            return false;
        }
        Boolean f = foreign;
        if (f == null) {
            String hit = ForeignPatches.touching("net/minecraft/server/MinecraftServer", "initializeKeyPair");
            foreign = f = hit != null;
            if (hit != null) {
                Guard.disable(Feature.JOIN_KEYPAIR, "another mod changes the server key pair: " + hit);
            }
        }
        return !f;
    }

    /** MinecraftServer.initializeKeyPair's call to Crypt.generateKeyPair (server thread). */
    public static KeyPair take(Operation<KeyPair> original) {
        CompletableFuture<KeyPair> f;
        synchronized (KeyPairs.class) {
            f = next;
            next = null;
        }
        if (f == null || !usable()) {
            return original.call();
        }
        KeyPair k = null;
        try {
            if (!f.isDone()) {
                waited++;
            }
            k = f.join();
        } catch (Throwable e) {
            // the background call failed: vanilla's own call decides (and fails the same way if it must)
        }
        prefetch();
        if (k == null) {
            return original.call();
        }
        taken++;
        return k;
    }
}
