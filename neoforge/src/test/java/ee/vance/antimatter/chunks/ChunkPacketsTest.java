package ee.vance.antimatter.chunks;

import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchStartPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import org.junit.jupiter.api.Test;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkPacketsTest {
    /** NeoForge sends every chunk in a bundle: not seen in there, no chunk is ever spread beside NeoForge. */
    @Test
    void chunksAreFoundInABundle() throws Exception {
        Packet<ClientGamePacketListener> chunk = chunk(), other = ClientboundChunkBatchStartPacket.INSTANCE;
        assertTrue(ChunkPackets.chunk(chunk));
        assertTrue(ChunkPackets.chunk(new ClientboundBundlePacket(List.of(chunk, other))));
        assertTrue(ChunkPackets.chunk(new ClientboundBundlePacket(List.of(other, chunk))));
        assertFalse(ChunkPackets.chunk(other));
        assertFalse(ChunkPackets.chunk(new ClientboundBundlePacket(List.of())));
        assertFalse(ChunkPackets.chunk(new ClientboundBundlePacket(List.of(other, other))));
    }

    /** The bundle of a creature is not searched to its end. */
    @Test
    void longBundlesAreNotSearched() throws Exception {
        List<Packet<? super ClientGamePacketListener>> many = new ArrayList<>();
        for (int i = 0; i < 5; i++) many.add(ClientboundChunkBatchStartPacket.INSTANCE);
        many.add(chunk());
        assertFalse(ChunkPackets.chunk(new ClientboundBundlePacket(many)));
    }

    private static ClientboundLevelChunkWithLightPacket chunk() throws Exception {
        Field f = Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return (ClientboundLevelChunkWithLightPacket) ((Unsafe) f.get(null)).allocateInstance(ClientboundLevelChunkWithLightPacket.class);
    }
}
