package ee.vance.antimatter.mixin.simsave;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.sim.EagerSave;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** sim.eagerSave: the save every five minutes writes the entities of a few chunks per tick, not of all chunks in one tick. */
@Mixin(PersistentEntitySectionManager.class)
public abstract class EntityAutosaveMixin<T extends EntityAccess> implements EagerSave.Entities {
    @Shadow @Final private Long2ObjectMap<Visibility> chunkVisibility;
    /** Chunks of the running autosave, and how many of them are done. */
    @Unique private long[] am$chunks;
    @Unique private int am$done;
    /** Saving was switched off by a command: nothing is written until it is on again. */
    @Unique private BooleanSupplier am$paused = () -> false;

    @Override
    public void am$paused(BooleanSupplier paused) {
        this.am$paused = paused;
    }

    @Shadow
    private LongSet getAllChunksToSave() {
        throw new AssertionError();
    }

    @Shadow
    private boolean storeChunkSections(long chunk, Consumer<T> saved) {
        throw new AssertionError();
    }

    @Shadow
    private boolean processChunkUnload(long chunk) {
        throw new AssertionError();
    }

    @Inject(method = "autoSave", at = @At("HEAD"), cancellable = true)
    private void am$spread(CallbackInfo ci) {
        boolean behind = this.am$chunks != null;
        this.am$chunks = null;
        if (EagerSave.autosave && !behind && Feature.SIM_EAGER_SAVE.on()) {
            this.am$chunks = this.getAllChunksToSave().toLongArray();
            this.am$done = 0;
            ci.cancel();
        }
    }

    @Inject(method = "saveAll", at = @At("HEAD"))
    private void am$all(CallbackInfo ci) {
        this.am$chunks = null;
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void am$some(CallbackInfo ci) {
        long[] chunks = this.am$chunks;
        if (chunks == null || this.am$paused.getAsBoolean()) return;
        int end = Math.min(chunks.length, this.am$done + chunks.length / EagerSave.TICKS + 1);
        for (int i = this.am$done; i < end; i++) {
            if (this.chunkVisibility.get(chunks[i]) == Visibility.HIDDEN) this.processChunkUnload(chunks[i]);
            else this.storeChunkSections(chunks[i], e -> { });
        }
        this.am$done = end;
        if (end == chunks.length) this.am$chunks = null;
    }
}
