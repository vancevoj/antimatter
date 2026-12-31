package ee.vance.antimatter.mixin.simticks;

import ee.vance.antimatter.sim.ChunkTick;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** sim.chunkTick: the visible holder map (replaced by a fresh copy on every change). */
@Mixin(ChunkMap.class)
public abstract class ChunkMapTickAccess implements ChunkTick.MapAccess {
    @Shadow
    private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

    @Unique
    private final ChunkTick.Kept am$kept = new ChunkTick.Kept();

    @Override
    public ChunkTick.Kept am$kept() {
        return this.am$kept;
    }

    @Override
    public Long2ObjectLinkedOpenHashMap<ChunkHolder> am$visibleChunkMap() {
        return this.visibleChunkMap;
    }
}
