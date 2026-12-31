package ee.vance.antimatter.mixin.lightengine;

import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import org.spongepowered.asm.mixin.Mixin;

/**
 * No change: lets the plugin see whether another mod changes how a chunk answers getBlockState; then the light engine
 * asks the chunk for every block instead of reading the section palette.
 */
@Mixin({LevelChunk.class, ProtoChunk.class})
public abstract class ChunkStateCheck {
}
