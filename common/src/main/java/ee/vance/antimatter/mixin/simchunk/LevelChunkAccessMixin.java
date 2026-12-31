package ee.vance.antimatter.mixin.simchunk;

import ee.vance.antimatter.sim.ChunkAccess;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Unique;

/**
 * sim.chunkAccess: the level's last chunk, reused while the chunk source's cache is unchanged (server thread only).
 * An overwrite of the one-line vanilla method (an injector here allocated a callback object on the hottest call in
 * the game); the vanilla call is kept as the fallback, so injections into it from other mods still find their target,
 * and the fast path stays off when another mod mixes into this method.
 */
@Mixin(Level.class)
public abstract class LevelChunkAccessMixin {
    @Unique
    private ChunkAccess.Epoch am$source;
    @Unique
    private Thread am$main;
    @Unique
    private boolean am$probed;
    @Unique
    private LevelChunk am$lastChunk;
    @Unique
    private int am$lastX, am$lastZ, am$lastEpoch;

    /**
     * @author Antimatter (sim.chunkAccess)
     * @reason The level's last chunk is returned again while the chunk source's cache is unchanged; that is exactly
     * the chunk vanilla's cache lookup returns, with no side effect skipped.
     */
    @Overwrite
    public LevelChunk getChunk(int chunkX, int chunkZ) {
        ChunkAccess.Epoch e = this.am$source;
        if (e != null) {
            boolean main = Thread.currentThread() == this.am$main;
            LevelChunk c = this.am$lastChunk;
            if (main && c != null && chunkX == this.am$lastX && chunkZ == this.am$lastZ && e.am$epoch() == this.am$lastEpoch
                    && ChunkAccess.ready()) {
                ChunkAccess.hits++;
                return c;
            }
            LevelChunk r = (LevelChunk) ((Level) (Object) this).getChunk(chunkX, chunkZ, ChunkStatus.FULL);
            if (main) {
                ChunkAccess.misses++;
                this.am$lastChunk = r;
                this.am$lastX = chunkX;
                this.am$lastZ = chunkZ;
                this.am$lastEpoch = e.am$epoch();
            }
            return r;
        }
        LevelChunk r = (LevelChunk) ((Level) (Object) this).getChunk(chunkX, chunkZ, ChunkStatus.FULL);
        if (!this.am$probed) {
            this.am$probed = true;
            if (!((Level) (Object) this).isClientSide() && ((Level) (Object) this).getChunkSource() instanceof ChunkAccess.Epoch ep && ChunkAccess.ready()) {
                this.am$main = ep.am$mainThread();
                this.am$source = ep;
            }
        }
        return r;
    }
}
