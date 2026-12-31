package ee.vance.antimatter.memory;

import net.minecraft.client.gui.font.CodepointMap;
import net.minecraft.client.gui.font.providers.UnihexProvider;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * The glyphs of Minecraft's large font (every writing of the world, 68,000 pictures of 16 lines, and once more for
 * Japanese) as rows of numbers instead of four objects each. A glyph becomes an object again when a text needs it,
 * and the game keeps that one. Blocks of 256 glyphs that both fonts have in common are held once.
 */
public final class PackedGlyphs {
    /** 256 neighbouring glyphs. at: place of the first line in lines, or -1; the sizes are the game's. */
    private record Block(short[] at, byte[] wide, byte[] left, byte[] right, short[] lines) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Block b && Arrays.equals(at, b.at) && Arrays.equals(wide, b.wide) && Arrays.equals(left, b.left) && Arrays.equals(right, b.right) && Arrays.equals(lines, b.lines);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(lines) * 31 + Arrays.hashCode(at);
        }
    }

    /** Lines of one glyph, read from its block. */
    private record Lines(short[] lines, int at, int bitWidth) implements UnihexProvider.LineData {
        @Override
        public int line(int i) {
            return switch (bitWidth) {
                case 8 -> (lines[at + (i >> 1)] << (i & 1) * 8 + 16) & 0xFF000000;
                case 16 -> lines[at + i] << 16;
                default -> lines[at + i * 2] << 16 | lines[at + i * 2 + 1] & 0xFFFF;
            };
        }
    }

    /** Weak on both sides: a font that is gone (another resource pack) leaves nothing here. */
    private static final Map<Block, WeakReference<Block>> SHARED = new WeakHashMap<>();
    private final Block[] blocks;

    private PackedGlyphs(Block[] blocks) {
        this.blocks = blocks;
    }

    /** Null when a glyph is not of the game's own kind (then the game's table stays). */
    public static PackedGlyphs of(CodepointMap<UnihexProvider.Glyph> glyphs) {
        Object[][] map = glyphs.blockMap;
        Block[] out = new Block[map.length];
        int used = 0;
        short[] lines = new short[256 * 32];
        for (int b = 0; b < map.length; b++) {
            Object[] g = map[b];
            if (g == glyphs.empty) continue;
            short[] at = new short[256];
            byte[] wide = new byte[256], left = new byte[256], right = new byte[256];
            int n = 0;
            boolean any = false;
            for (int i = 0; i < 256; i++) {
                at[i] = -1;
                if (!(g[i] instanceof UnihexProvider.Glyph x)) continue;
                any = true;
                UnihexProvider.LineData d = x.contents();
                int w = d.bitWidth();
                if (w != 8 && w != 16 && w != 24 && w != 32 || x.left() != (byte) x.left() || x.right() != (byte) x.right()) return null;
                at[i] = (short) n;
                wide[i] = (byte) w;
                left[i] = (byte) x.left();
                right[i] = (byte) x.right();
                for (int l = 0; l < 16; l++) {
                    int v = d.line(l);
                    if (w == 8) {
                        if ((l & 1) == 0) lines[n] = (short) (v >>> 16 & 0xFF00);
                        else lines[n++] |= (short) (v >>> 24);
                    } else {
                        lines[n++] = (short) (v >>> 16);
                        if (w > 16) lines[n++] = (short) v;
                    }
                }
            }
            if (!any) continue;
            Block k = new Block(at, wide, left, right, Arrays.copyOf(lines, n));
            synchronized (SHARED) {
                var had = SHARED.get(k);
                Block same = had == null ? null : had.get();
                if (same == null) SHARED.put(k, new WeakReference<>(k));
                else k = same;
            }
            out[b] = k;
            used = b + 1;
        }
        return new PackedGlyphs(Arrays.copyOf(out, used));
    }

    public UnihexProvider.Glyph get(int codepoint) {
        int b = codepoint >> 8;
        if (b < 0 || b >= blocks.length || blocks[b] == null) return null;
        Block k = blocks[b];
        int i = codepoint & 0xFF;
        return k.at[i] < 0 ? null : new UnihexProvider.Glyph(new Lines(k.lines, k.at[i], k.wide[i]), k.left[i], k.right[i]);
    }

    /** Every glyph this has, in the order of the game's table. */
    public it.unimi.dsi.fastutil.ints.IntSet codepoints() {
        var out = new it.unimi.dsi.fastutil.ints.IntOpenHashSet();
        for (int b = 0; b < blocks.length; b++) if (blocks[b] != null) for (int i = 0; i < 256; i++) if (blocks[b].at[i] >= 0) out.add(b << 8 | i);
        return out;
    }
}
