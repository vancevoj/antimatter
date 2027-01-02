package net.neoforged.neoforge.event.level;

public abstract class ChunkEvent extends net.neoforged.bus.api.Event {
    private final net.minecraft.world.level.chunk.ChunkAccess chunk;
    public ChunkEvent(net.minecraft.world.level.chunk.ChunkAccess chunk) { this.chunk = chunk; }
    public net.minecraft.world.level.chunk.ChunkAccess getChunk() { return chunk; }
    public net.minecraft.world.level.LevelAccessor getLevel() { return chunk instanceof net.minecraft.world.level.chunk.LevelChunk l ? l.getLevel() : null; }
    public static class Load extends ChunkEvent {
        public Load(net.minecraft.world.level.chunk.ChunkAccess chunk) { super(chunk); }
    }
    public static class Unload extends ChunkEvent {
        public Unload(net.minecraft.world.level.chunk.ChunkAccess chunk) { super(chunk); }
    }
}
