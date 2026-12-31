package ee.vance.antimatter.mixin.simsave;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.sim.EagerSave;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/** sim.eagerSave: the walk over the chunks that wait to be saved, only when one of them may be saved. */
@Mixin(ChunkMap.class)
public abstract class EagerSaveMixin {
    @Shadow @Final private LongSet chunksToEagerlySave;
    @Shadow @Final private Long2LongMap nextChunkSaveTime;
    @Shadow @Final private AtomicInteger activeChunkWrites;
    @Shadow private volatile Long2ObjectLinkedOpenHashMap<ChunkHolder> visibleChunkMap;

    /** No waiting chunk may be saved before this moment (milliseconds, the game's clock). */
    @Unique private long am$due = Long.MIN_VALUE;
    /** The chunks of the last autosave that are not written yet. While there are any, the next one is the game's own: it writes everything at once. */
    @Unique private LongOpenHashSet am$autosave;

    @Shadow
    protected abstract boolean saveChunkIfNeeded(ChunkHolder chunk, long now);

    @Inject(method = "setChunkUnsaved", at = @At("HEAD"))
    private void am$added(ChunkPos pos, CallbackInfo ci) {
        this.am$due = Math.min(this.am$due, this.nextChunkSaveTime.getOrDefault(pos.pack(), -1L));
    }

    @Inject(method = "saveAllChunks", at = @At("HEAD"), cancellable = true)
    private void am$all(boolean flush, CallbackInfo ci) {
        this.am$due = Long.MIN_VALUE;
        if (!flush && EagerSave.autosave && this.am$autosave == null && Feature.SIM_EAGER_SAVE.on()) {
            // The pauses end now, and the next ticks save every chunk that changed, up to 20 a tick, instead of all of them in this one.
            this.nextChunkSaveTime.clear();
            LongOpenHashSet all = new LongOpenHashSet();
            for (ChunkHolder holder : this.visibleChunkMap.values()) {
                ChunkAccess chunk = holder.getLatestChunk();
                if ((chunk instanceof LevelChunk || chunk instanceof ImposterProtoChunk) && chunk.isUnsaved() && holder.wasAccessibleSinceLastSave()) {
                    all.add(holder.getPos().pack());
                }
            }
            this.chunksToEagerlySave.addAll(all);
            this.am$autosave = all.isEmpty() ? null : all;
            EagerSave.spread++;
            ci.cancel();
        } else {
            this.am$autosave = null;
        }
    }

    @Inject(method = "saveChunksEagerly", at = @At("HEAD"), cancellable = true)
    private void am$save(BooleanSupplier haveTime, CallbackInfo ci) {
        if (!Feature.SIM_EAGER_SAVE.on()) return;
        ci.cancel();
        long now = Util.getMillis();
        if (now < this.am$due) {
            EagerSave.skipped++;
            return;
        }
        long due = Long.MAX_VALUE;
        int saved = 0;
        LongIterator it = this.chunksToEagerlySave.iterator();
        while (it.hasNext()) {
            if (saved >= 20 || this.activeChunkWrites.get() >= 128 || !haveTime.getAsBoolean()) {
                due = now;
                break;
            }
            long pos = it.nextLong();
            ChunkHolder holder = this.visibleChunkMap.get(pos);
            ChunkAccess chunk = holder != null ? holder.getLatestChunk() : null;
            EagerSave.asked++;
            if (chunk == null || !chunk.isUnsaved()) {
                it.remove();
                this.am$written(pos);
            } else if (this.saveChunkIfNeeded(holder, now)) {
                saved++;
                it.remove();
                this.am$written(pos);
            } else {
                long pause = this.nextChunkSaveTime.getOrDefault(pos, -1L);
                due = Math.min(due, pause > now ? pause : now + EagerSave.AGAIN);
            }
        }
        this.am$due = due;
    }

    @Unique
    private void am$written(long pos) {
        if (this.am$autosave != null && this.am$autosave.remove(pos) && this.am$autosave.isEmpty()) this.am$autosave = null;
    }
}
