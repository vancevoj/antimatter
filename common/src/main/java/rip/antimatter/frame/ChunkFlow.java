package rip.antimatter.frame;

import rip.antimatter.core.Feature;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.network.Packet;
import java.util.Queue;

/** Yield between complete packets. Never reorder a chunk and its dependent block or entity updates. */
public final class ChunkFlow {
    private static long burst,frame;
    private static int applied;
    private static boolean drain;
    private static NetHandlerPlayClient owner;
    private static Queue<?> pending;

    /** Leave a complete, ordered suffix in the client's own packet queue. */
    public static boolean pause(Queue<?> queue, NetHandlerPlayClient client) {
        if (queue.isEmpty()) {
            burst = 0;
            return true;
        }
        if (!stop()) return false;
        pending=queue;
        owner=client;
        return true;
    }

    /** The old client normally polls packets only at a tick boundary. Finish that
     * batch on later render frames without a second network tick or a second queue. */
    public static void resume(NetHandlerPlayClient client) {
        Queue<?> queue=pending;
        NetHandlerPlayClient previous=owner;
        pending=null;
        owner=null;
        if (queue==null || client==null || client!=previous || !client.getNetworkManager().isChannelOpen()) return;
        // The network queue's size() traverses the entire backlog.
        for (int i=0;i<1000;i++) {
            if (pause(queue,client)) break;
            Packet packet=(Packet)queue.poll();
            if (packet==null) break;
            packet.processPacket(client);
            if (!client.getNetworkManager().isChannelOpen()) return;
        }
    }
    private ChunkFlow() {}
    public static void begin() {
        applied=0;
        frame=System.nanoTime();
        drain=burst!=0 && frame-burst>=20000000L;
    }
    public static void chunk() {
        if (!Feature.CHUNK_PACE.on()) return;
        if (burst==0) burst=System.nanoTime();
        applied++;
    }
    private static boolean stop() {
        if (drain || applied<2 || !Feature.CHUNK_PACE.on()) return false;
        long now=System.nanoTime();
        return now-frame>=2000000L && now-burst<20000000L;
    }
}
