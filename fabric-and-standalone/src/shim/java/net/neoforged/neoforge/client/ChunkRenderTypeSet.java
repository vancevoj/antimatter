package net.neoforged.neoforge.client;

import net.minecraft.client.renderer.RenderType;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** A small ordered set of chunk layers. */
public final class ChunkRenderTypeSet implements Iterable<RenderType> {
    private final List<RenderType> types;
    private ChunkRenderTypeSet(List<RenderType> types) { this.types = types; }
    private static final Map<RenderType, ChunkRenderTypeSet> ONE = new ConcurrentHashMap<>();
    public static ChunkRenderTypeSet of(RenderType t) { return ONE.computeIfAbsent(t, k -> new ChunkRenderTypeSet(List.of(k))); }
    public static ChunkRenderTypeSet union(Collection<ChunkRenderTypeSet> sets) {
        if (sets.size() == 1) return sets.iterator().next();
        return new ChunkRenderTypeSet(RenderType.chunkBufferLayers().stream().filter(t -> sets.stream().anyMatch(s -> s.contains(t))).toList());
    }
    public boolean contains(RenderType t) { return types.contains(t); }
    public boolean isEmpty() { return types.isEmpty(); }
    public List<RenderType> asList() { return types; }
    @Override public Iterator<RenderType> iterator() { return types.iterator(); }
}
