package ee.vance.antimatter.chunks;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;

/** Tells packets that bring a chunk from all others, for {@link ChunkPace}. */
public final class ChunkPackets {
    private ChunkPackets() {
    }

    /** The game sends a chunk by itself; NeoForge sends it in a bundle, followed by the light that its blocks give. */
    public static boolean chunk(Packet<?> packet) {
        if (packet instanceof ClientboundLevelChunkWithLightPacket) return true;
        if (!(packet instanceof ClientboundBundlePacket bundle)) return false;
        int looked = 0;
        for (Packet<?> part : bundle.subPackets()) {
            if (part instanceof ClientboundLevelChunkWithLightPacket) return true;
            if (++looked == 2) return false; // bundles of many things come with every creature
        }
        return false;
    }
}
