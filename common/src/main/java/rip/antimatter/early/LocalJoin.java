package rip.antimatter.early;

import rip.antimatter.core.Feature;
import net.minecraft.util.CryptManager;
import java.security.KeyPair;
import java.util.concurrent.FutureTask;

/** Run Minecraft's own fresh key creation alongside the save metadata read. No keys survive a start. */
public final class LocalJoin {
    private static FutureTask<KeyPair> next;
    private LocalJoin() {}

    public static synchronized void opening() {
        next = null;
        if (!Feature.JOIN_KEYPAIR.on()) return;
        next = new FutureTask<>(CryptManager::generateKeyPair);
        Thread t = new Thread(next,"Antimatter local join");
        t.setPriority(Thread.MIN_PRIORITY);
        t.setDaemon(true);
        t.start();
    }

    public static KeyPair take() {
        FutureTask<KeyPair> pending;
        synchronized (LocalJoin.class) { pending=next; next=null; }
        if (pending!=null && Feature.JOIN_KEYPAIR.on()) {
            try { return pending.get(); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            catch (java.util.concurrent.ExecutionException failure) { /* Retry through Minecraft. */ }
        }
        return CryptManager.generateKeyPair();
    }
}
