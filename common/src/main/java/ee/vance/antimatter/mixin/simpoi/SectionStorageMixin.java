package ee.vance.antimatter.mixin.simpoi;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.ai.village.poi.PoiSection;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.storage.SectionStorage;
import ee.vance.antimatter.sim.PoiWalk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** sim.poi: the sections of a chunk that exist, remembered until one is added. */
@Mixin(SectionStorage.class)
public abstract class SectionStorageMixin<R, P> implements PoiWalk.Columns {
    @Shadow @Final protected LevelHeightAccessor levelHeightAccessor;
    @Unique private static final PoiSection[] am$none = new PoiSection[0];
    @Unique private final Long2ObjectOpenHashMap<PoiSection[]> am$columns = new Long2ObjectOpenHashMap<>();

    @Shadow
    protected abstract Optional<R> getOrLoad(long section);

    @Override
    public PoiSection[] am$column(int x, int z) {
        long key = ChunkPos.pack(x, z);
        PoiSection[] column = this.am$columns.get(key);
        if (column == null) {
            List<PoiSection> found = new ArrayList<>();
            for (int y = this.levelHeightAccessor.getMinSectionY(); y <= this.levelHeightAccessor.getMaxSectionY(); y++) {
                Optional<R> section = this.getOrLoad(SectionPos.asLong(x, y, z));
                if (section.isPresent()) found.add((PoiSection) section.get());
            }
            this.am$columns.put(key, column = found.isEmpty() ? am$none : found.toArray(am$none));
        }
        return column;
    }

    @Inject(method = "getOrCreate", at = @At("RETURN"))
    private void am$created(long section, CallbackInfoReturnable<R> cir) {
        this.am$columns.remove(ChunkPos.pack(SectionPos.x(section), SectionPos.z(section)));
    }

    @Inject(method = "unpackChunk(Lnet/minecraft/world/level/ChunkPos;Lnet/minecraft/world/level/chunk/storage/SectionStorage$PackedChunk;)V", at = @At("RETURN"))
    private void am$unpacked(ChunkPos pos, @org.spongepowered.asm.mixin.injection.Coerce Object chunk, CallbackInfo ci) {
        this.am$columns.remove(pos.pack());
    }
}
