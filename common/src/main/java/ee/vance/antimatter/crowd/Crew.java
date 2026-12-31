package ee.vance.antimatter.crowd;

import com.mojang.blaze3d.vertex.PoseStack;
import ee.vance.antimatter.core.Log;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import org.joml.Vector3f;

import java.util.concurrent.locks.LockSupport;

/** One more core for {@link Crowd}, with entity renderers and models of its own, so no pose is ever shared. */
public final class Crew extends Thread {
    /** Scratch vectors for code that keeps one per game. */
    public final Vector3f animation = new Vector3f(), normal = new Vector3f(), point = new Vector3f();
    final Recorder recorder;
    final PoseStack poses = new PoseStack();
    final int index;
    volatile EntityRenderDispatcher dispatcher;
    BlockEntityRenderDispatcher blocks;
    volatile boolean parked;
    /** This entity needs something only the game thread may do (set by {@link Crowd#bail}). */
    boolean bailed;
    Crew next;

    Crew(int index, Recorder recorder) {
        super("Antimatter Crowd " + index);
        this.index = index;
        this.recorder = recorder;
        setDaemon(true);
    }

    @Override
    public void run() {
        Crowd.Round last = null;
        long idleSince = System.nanoTime();
        while (true) {
            Crowd.Round r = Crowd.round;
            if (r == null || r == last || dispatcher == null) {
                if (System.nanoTime() - idleSince < 20_000L) {
                    Thread.onSpinWait();
                    continue;
                }
                parked = true;
                if (Crowd.round == r) LockSupport.parkNanos(this, 100_000_000L);
                parked = false;
                if (Crowd.round != r && next != null && next.parked) LockSupport.unpark(next);
                continue;
            }
            try {
                Crowd.work(r, index, dispatcher, recorder, poses, this);
            } catch (Throwable t) {
                Log.warn("Crowd worker: " + t);
            }
            last = r;
            idleSince = System.nanoTime();
        }
    }
}
