package ee.vance.antimatter.chunks;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.ForeignPatches;
import ee.vance.antimatter.core.Guard;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.world.level.chunk.HashMapPalette;
import net.minecraft.world.level.chunk.LinearPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.SingleValuePalette;

/**
 * Reads from the live palette and packed words that PalettedContainer.get captured for this call.
 * No per-section data, invalidation or change to writers. The very same objects handle missing entries.
 */
public final class PaletteReads {
    private PaletteReads() {
    }

    // No mixin inspection in the hot path, and no inspection until the first real read.
    private static final class Hooks {
        /** Nobody else changes the read itself: then the game's own calls can be made directly, without the detour of a wrapped one. */
        static final boolean DIRECT = direct();
        static final boolean CLEAR = check();

        private static boolean direct() {
            try {
                return ForeignPatches.touching("net.minecraft.world.level.chunk.PalettedContainer", "get") == null;
            } catch (Throwable t) {
                return false;
            }
        }

        private static boolean check() {
            try {
                String who = ForeignPatches.touching("net.minecraft.world.level.chunk.PalettedContainer", "get");
                if (who == null) {
                    who = ForeignPatches.on("net.minecraft.util.SimpleBitStorage");
                }
                if (who != null) {
                    Guard.disable(Feature.PALETTE_READS, "another mod changes palette reads (" + who + ")");
                    return false;
                }
                return true;
            } catch (Throwable t) {
                Guard.fail(Feature.PALETTE_READS, t);
                return false;
            }
        }
    }

    public static boolean clear() {
        return Hooks.CLEAR;
    }

    /** Another mod changes the storage or its palettes, but not the read: their own methods are called as the game does. */
    public static boolean direct() {
        return Hooks.DIRECT;
    }

    /**
     * Each common implementation gets its own call site. A mix of single, linear and hash palettes otherwise
     * makes this one of the most frequent non-inlined interface calls on both client and server.
     */
    public static <T> T value(Palette<T> palette, int id) {
        if (palette instanceof LinearPalette<T> linear) {
            return linear.valueFor(id);
        }
        if (palette instanceof HashMapPalette<T> hash) {
            return hash.valueFor(id);
        }
        if (palette instanceof SingleValuePalette<T> single) {
            return single.valueFor(id);
        }
        return palette.valueFor(id);
    }

    /** Fixed-width entries never straddle words. The padding at the top of a 5, 6 or 7 bit word is unused. */
    public static int id(SimpleBitStorage storage, int index) {
        if (index < 0 || index >= storage.getSize()) {
            return storage.get(index);
        }
        long[] words = storage.getRaw();
        // Java masks long shifts to six bits, so the 4 and 8 bit cases can use the absolute bit position.
        return switch (storage.getBits()) {
            case 4 -> (int) (words[index >>> 4] >>> (index << 2)) & 15;
            case 5 -> (int) (words[index / 12] >>> (index % 12 * 5)) & 31;
            case 6 -> (int) (words[index / 10] >>> (index % 10 * 6)) & 63;
            case 7 -> (int) (words[index / 9] >>> (index % 9 * 7)) & 127;
            case 8 -> (int) (words[index >>> 3] >>> (index << 3)) & 255;
            default -> storage.get(index);
        };
    }
}
