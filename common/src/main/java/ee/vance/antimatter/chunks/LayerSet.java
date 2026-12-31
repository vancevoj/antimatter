package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import it.unimi.dsi.fastutil.objects.ObjectArraySet;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import net.minecraft.client.renderer.RenderType;

import java.util.NoSuchElementException;

/**
 * Vanilla's ordered section layers with one membership word instead of an extra array per section.
 * A noncanonical element, including one with custom equality, sends the set back to the vanilla scan.
 */
public final class LayerSet extends ObjectArraySet<RenderType> {
    private static final LayerIndex INDEX = new LayerIndex(RenderType.chunkBufferLayers(), layer -> layer.chunkLayerId);
    private long present;
    private boolean scan;

    public LayerSet(int capacity) {
        super(capacity);
    }

    static boolean neverAdded(RenderType layer) {
        return INDEX.neverAdded(INDEX.bit(layer, layer.chunkLayerId));
    }

    @Override
    public boolean add(RenderType k) {
        long bit = k == null ? 0 : INDEX.bit(k, k.chunkLayerId);
        INDEX.record(bit);
        boolean added = super.add(k);
        if (added) {
            scan |= bit == 0;
            present |= bit;
        }
        return added;
    }

    @Override
    public boolean contains(Object o) {
        if (!scan && Feature.CHUNK_LAYER_BITS.on() && o instanceof RenderType layer) {
            long bit = INDEX.bit(layer, layer.chunkLayerId);
            if (bit != 0) {
                return (present & bit) != 0;
            }
        }
        return super.contains(o);
    }

    @Override
    public boolean remove(Object k) {
        boolean removed = super.remove(k);
        if (removed) {
            rebuild();
        }
        return removed;
    }

    @Override
    public void clear() {
        super.clear();
        present = 0;
        scan = false;
    }

    @Override
    public ObjectIterator<RenderType> iterator() {
        ObjectIterator<RenderType> it = super.iterator();
        return new ObjectIterator<>() {
            @Override
            public boolean hasNext() {
                return it.hasNext();
            }

            @Override
            public RenderType next() {
                if (!it.hasNext()) {
                    throw new NoSuchElementException();
                }
                return it.next();
            }

            @Override
            public void remove() {
                it.remove();
                rebuild();
            }
        };
    }

    private void rebuild() {
        present = 0;
        scan = false;
        ObjectIterator<RenderType> it = super.iterator();
        while (it.hasNext()) {
            RenderType k = it.next();
            long bit = k == null ? 0 : INDEX.bit(k, k.chunkLayerId);
            if (bit == 0) {
                scan = true;
                return;
            }
            present |= bit;
        }
    }
}
