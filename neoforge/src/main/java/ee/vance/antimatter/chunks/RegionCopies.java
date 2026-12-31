package ee.vance.antimatter.chunks;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.core.Log;
import net.minecraft.util.BitStorage;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.LinearPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;
import java.util.Arrays;

/**
 * chunks.regionCopies: a mesh build's block snapshot reuses the copy an earlier build took of the same section while
 * that section still holds exactly the same blocks.
 *
 * <p>Vanilla snapshots every section of the 3x3 chunk columns around a section it meshes ({@code RenderChunk}: a deep
 * copy of each section's block palette and bit storage), in a fresh cache each frame. A column next to the view edge
 * is copied again for each of its own and its neighbours' builds, frame after frame: 4 to 6 MB/s of garbage on the
 * render thread in flight. Here the last copy stays with the section (the 1,024 most recently copied ones), and a
 * build takes it only after comparing it with the section as it is now: the same palette entries in the same order and
 * the same storage bits, so every block reads the same. A copy is never written by anyone, as in vanilla. Sections of
 * one block type keep vanilla's copy (it shares the palette, so it is cheap and stays vanilla's object).
 */
public final class RegionCopies {
    /** Sections that keep their last copy (most recently copied first out of the ring). */
    private static final int RING = 1024;
    private static final PalettedContainer<?>[] ring = new PalettedContainer<?>[RING];
    private static int next;

    private static final boolean OK;
    private static final VarHandle DATA;
    private static final MethodHandle STORAGE;
    private static final MethodHandle PALETTE;

    static {
        VarHandle d = null;
        MethodHandle s = null, p = null;
        boolean ok = false;
        try {
            Class<?> rec = Class.forName("net.minecraft.world.level.chunk.PalettedContainer$Data");
            MethodHandles.Lookup l = MethodHandles.privateLookupIn(PalettedContainer.class, MethodHandles.lookup());
            d = l.findVarHandle(PalettedContainer.class, "data", rec);
            MethodHandles.Lookup lr = MethodHandles.privateLookupIn(rec, MethodHandles.lookup());
            s = lr.findVirtual(rec, "storage", MethodType.methodType(BitStorage.class)).asType(MethodType.methodType(BitStorage.class, Object.class));
            p = lr.findVirtual(rec, "palette", MethodType.methodType(Palette.class)).asType(MethodType.methodType(Palette.class, Object.class));
            ok = true;
        } catch (Throwable t) {
            Log.warn("chunks.regionCopies: paletted container internals not reachable (" + t + "), vanilla's copies are used");
        }
        DATA = d;
        STORAGE = s;
        PALETTE = p;
        OK = ok;
    }

    /** What a section keeps: its last copy. */
    public interface Holder {
        PalettedContainer<BlockState> antimatter$regionCopy();

        void antimatter$regionCopy(PalettedContainer<BlockState> copy);
    }

    private RegionCopies() {
    }

    /** RenderChunk's copy of one section's blocks. */
    @SuppressWarnings("unchecked")
    public static PalettedContainer<BlockState> copy(PalettedContainer<BlockState> live, Operation<PalettedContainer<BlockState>> original) {
        if (!OK || !Feature.REGION_COPIES.on() || !RenderSystem.isOnRenderThread()) {
            return original.call(live);
        }
        try {
            Object d = DATA.get(live);
            BitStorage st = (BitStorage) STORAGE.invokeExact(d);
            if (!(st instanceof SimpleBitStorage)) {
                return original.call(live);
            }
            Holder h = (Holder) live;
            PalettedContainer<BlockState> c = h.antimatter$regionCopy();
            if (c != null && same(st, (Palette<?>) PALETTE.invokeExact(d), DATA.get(c))) {
                return c;
            }
            PalettedContainer<BlockState> fresh = original.call(live);
            if (c == null) {
                PalettedContainer<?> out = ring[next];
                if (out != null) {
                    ((Holder) out).antimatter$regionCopy(null);
                }
                ring[next] = live;
                next = (next + 1) & (RING - 1);
            }
            h.antimatter$regionCopy(fresh);
            return fresh;
        } catch (Throwable t) {
            Guard.fail(Feature.REGION_COPIES, t);
            Arrays.fill(ring, null);
            return original.call(live);
        }
    }

    /** Whether two containers read the same value at every position (tests). */
    static boolean same(PalettedContainer<?> live, PalettedContainer<?> copy) throws Throwable {
        Object d = DATA.get(live);
        return same((BitStorage) STORAGE.invokeExact(d), (Palette<?>) PALETTE.invokeExact(d), DATA.get(copy));
    }

    /** Whether a copy's data reads the same block at every position as the live storage and palette. */
    private static boolean same(BitStorage st, Palette<?> pal, Object copyData) throws Throwable {
        BitStorage cs = (BitStorage) STORAGE.invokeExact(copyData);
        if (!(cs instanceof SimpleBitStorage) || cs.getBits() != st.getBits() || cs.getSize() != st.getSize()) {
            return false;
        }
        Palette<?> cp = (Palette<?>) PALETTE.invokeExact(copyData);
        Class<?> k = pal.getClass();
        if (cp.getClass() != k || k != LinearPalette.class && k != HashMapPalette.class) {
            return false;
        }
        int n = pal.getSize();
        if (cp.getSize() != n) {
            return false;
        }
        for (int i = 0; i < n; i++) {
            if (cp.valueFor(i) != pal.valueFor(i)) {
                return false;
            }
        }
        return Arrays.equals(cs.getRaw(), st.getRaw());
    }
}
