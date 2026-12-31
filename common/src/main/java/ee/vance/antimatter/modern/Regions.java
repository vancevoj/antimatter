package ee.vance.antimatter.modern;

import com.google.common.collect.ImmutableMap;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * What a section is built from, handed to the builders without copying a block. The game copies the blocks of 27
 * sections for every frame that has something to build. Here the builders read the section's own data, and the data is
 * copied when somebody changes a block of it (by the mixin on PalettedContainer): the builders keep the old one, which
 * nobody writes any more. Only the game thread hands out and changes a client's sections, so no lock is needed.
 */
public final class Regions {
    /** The block entities of the chunks asked for in this frame: the game copies them for each of a chunk's sections. */
    private static final IdentityHashMap<LevelChunk, ImmutableMap<BlockPos, BlockEntity>> ENTITIES = new IdentityHashMap<>();

    private Regions() {
    }

    /** A cache of regions lives for one frame, and so do these lists. */
    public static void frame() {
        if (!ENTITIES.isEmpty()) ENTITIES.clear();
    }

    /** A snapshot's blocks: the section's own data, which from now on is copied before the next change. */
    public static PalettedContainer<BlockState> share(PalettedContainer<BlockState> live) {
        PalettedContainer<BlockState> still = live.antimatter$shared;
        if (still != null) return still;
        PalettedContainer.Data<BlockState> d = live.data;
        live.antimatter$shared = still = new PalettedContainer<>(live.strategy, d.configuration(), d.storage(), d.palette());
        return still;
    }

    /** Somebody is about to change the section: its data gets a copy of its own, the builders keep what they have. */
    public static <T> PalettedContainer.Data<T> unshare(PalettedContainer<T> live) {
        live.antimatter$shared = null;
        return live.data = live.data.copy();
    }

    /** A snapshot's block entities: one list for all sections of a chunk in a frame. */
    public static ImmutableMap<BlockPos, BlockEntity> entities(LevelChunk chunk, Map<BlockPos, BlockEntity> map) {
        return map.isEmpty() ? ImmutableMap.of() : ENTITIES.computeIfAbsent(chunk, c -> ImmutableMap.copyOf(map));
    }

    public static boolean on() {
        return Feature.REGION_COPIES.on() && RenderSystem.isOnRenderThread();
    }
}
