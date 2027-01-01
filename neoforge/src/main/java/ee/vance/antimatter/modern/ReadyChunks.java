package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.fx.Foreign;
import java.util.Set;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * A chunk from the server is unpacked on the network thread that received it: its sections, heightmaps and the lowest
 * sunlit block of every column. The game does all of that on the render thread when the packet's turn comes, several
 * chunks in one frame while flying. Here the render thread puts the finished chunk in its place and makes the block
 * entities. The same methods of the game run on the same bytes.
 */
public final class ReadyChunks {
    private ReadyChunks() {
    }

    /** Asked once, with the first chunk: a mod that has a hand in how a chunk is made or read expects the render thread there. */
    private static final class Others {
        static final boolean NONE = none();

        private static boolean none() {
            try {
                String c = "net.minecraft.world.level.chunk.", who = Foreign.touchingAny(Set.of("read", "setHeightmap", "initializeLightSources", "replaceWithPacketData"),
                        c + "LevelChunk", c + "ChunkAccess", c + "LevelChunkSection", c + "PalettedContainer");
                if (who == null) who = Foreign.touchingAny(Set.of("<init>"), c + "ChunkAccess", c + "LevelChunkSection", c + "PalettedContainer");
                // A chunk has a second constructor, in which the server finishes one it has just made. What takes that unfinished chunk hangs there (Fabric API does) and is never asked here.
                if (who == null) for (var hit : ForeignPatches.hits(c + "LevelChunk", Set.of("<init>"))) if (!hit.desc().contains("Lnet/minecraft/world/level/chunk/ProtoChunk;")) who = "LevelChunk <- " + hit.mixin() + "." + hit.handler();
                if (who != null) Guard.disable(Feature.CHUNK_READY, "another mod has a hand in how chunks are made (" + who + ")");
                return who == null;
            } catch (Throwable t) {
                Guard.fail(Feature.CHUNK_READY, t);
                return false;
            }
        }
    }

    /** Network thread, before the packet waits for the render thread. The level may already be about to change: {@link #take} checks it. */
    public static void unpack(ClientLevel level, ClientboundLevelChunkWithLightPacket packet) {
        if (level == null || !Feature.CHUNK_READY.on() || !Others.NONE) return;
        try {
            ClientboundLevelChunkPacketData data = packet.chunkData();
            LevelChunk chunk = new LevelChunk(level, new ChunkPos(packet.x(), packet.z()));
            FriendlyByteBuf bytes = data.getReadBuffer();
            for (LevelChunkSection section : chunk.getSections()) section.read(bytes);
            data.getHeightmaps().forEach(chunk::setHeightmap);
            chunk.initializeLightSources();
            data.antimatter$chunk = chunk;
        } catch (IndexOutOfBoundsException | IllegalArgumentException | net.minecraft.world.level.chunk.MissingPaletteEntryException e) {
            // made for a level of another height: the render thread unpacks it when that level is there
        } catch (Throwable t) {
            Guard.fail(Feature.CHUNK_READY, t);
        }
    }

    /** Render thread: the finished chunk, or null when it was made for another level. */
    public static LevelChunk take(ClientboundLevelChunkPacketData data, Object level, ChunkPos pos) {
        LevelChunk chunk = data.antimatter$chunk;
        if (chunk == null || chunk.getLevel() != level || !chunk.getPos().equals(pos)) return null;
        return chunk;
    }

    /** Whether this chunk already holds what the packet says. */
    public static boolean holds(LevelChunk chunk, ClientboundLevelChunkPacketData data) {
        return data.antimatter$chunk == chunk;
    }

    /** The packet is through: it lets go of the chunk and with it of the world. */
    public static void done(ClientboundLevelChunkPacketData data) {
        data.antimatter$chunk = null;
    }
}
