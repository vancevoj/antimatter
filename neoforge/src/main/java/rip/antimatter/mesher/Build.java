package rip.antimatter.mesher;

import rip.antimatter.modern.WaterSheets;
import rip.antimatter.modern.Undersides;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.QuadInstance;
import com.mojang.blaze3d.vertex.VertexSorting;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import rip.antimatter.api.ShaderBridge;
import rip.antimatter.core.Feature;
import rip.antimatter.modern.Solid;
import rip.antimatter.modern.Uploads;
import rip.antimatter.modern.FaceOrder;
import rip.antimatter.terrain.LeafCulling;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import net.minecraft.client.renderer.block.BlockModelLighter;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCompiler;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.BitStorage;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.GlobalPalette;
import net.minecraft.world.level.chunk.Palette;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.SingleThreadedRandomSource;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.lighting.BlockLightEngine;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.lighting.SkyLightEngine;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.lighting.SkyLightSectionStorage;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.List;

/**
 * Builds one section: the same faces in the same order with the same bytes as the game's SectionCompiler. Blocks and
 * their light lie in one array of plain numbers, 16 blocks and two more on every side; which blocks show anything at all
 * is decided for a row of blocks at once; what belongs to a block state or a model was worked out before ({@link Table}).
 * One per builder thread.
 */
final class Build {
    // ---- one cell: number of the state (16 bits), light of the block and of the sky (4 bits each), and these
    static final int LIT = 1 << 24, THIN = 1 << 25, BRIGHT = 1 << 26, ODD = 1 << 27, SOLID = 1 << 28, WORK = 1 << 29, COVER = 1 << 30, GLOW = 1 << 31;
    static final int WIDE = 20, LAYER = WIDE * WIDE, CELLS = LAYER * WIDE;
    static final int[] OFF = {-LAYER, LAYER, -WIDE, WIDE, -1, 1};
    /** Where a cell lies: in which of the 27 sections, and its number there. */
    private static final byte[] SECTION = new byte[CELLS];
    private static final short[] INSIDE = new short[CELLS];
    /** The game's four neighbors of a corner per side, and which corner of the quad gets which of the four sums. */
    private static final int[][] SIDES = new int[6][4], CORNER = new int[6][4];

    static {
        for (int i = 0; i < CELLS; i++) {
            int x = i % WIDE + 14, z = i / WIDE % WIDE + 14, y = i / LAYER + 14;
            SECTION[i] = (byte) ((x >> 4) + (y >> 4) * 3 + (z >> 4) * 9);
            INSIDE[i] = (short) ((y & 15) << 8 | (z & 15) << 4 | x & 15);
        }
        for (Direction d : Part.DIRS) {
            var info = BlockModelLighter.AdjacencyInfo.fromFacing(d);
            for (int k = 0; k < 4; k++) SIDES[d.ordinal()][k] = OFF[info.corners[k].ordinal()];
            var r = BlockModelLighter.AmbientVertexRemap.fromFacing(d);
            CORNER[d.ordinal()] = new int[]{r.vert0, r.vert1, r.vert2, r.vert3};
        }
    }

    final int[] cells = new int[CELLS];
    /** Per row (y * 20 + z): bit x is set for a full block; for a block with something to build; for one that full blocks around it hide. */
    private final int[] solid = new int[LAYER], work = new int[LAYER], cover = new int[LAYER];
    /** The same for blocks that hold the fluid of this section (water, nearly always; the first one met counts). */
    private final int[] wet = new int[LAYER];
    private net.minecraft.world.level.material.Fluid sea;
    private int[] palette = new int[256];
    /** What a palette entry adds to those rows: bit 0 full, 16 something to build, 32 hidden by full neighbors, 48 the fluid. */
    private long[] marks = new long[256];
    private final byte[][] blockLight = new byte[27][], skyLight = new byte[27][];
    /** The light comes from another mod's engine. */
    private boolean asks;
    private final int[] blockFlat = new int[27], skyFlat = new int[27];
    /** No light data of its own: the lowest layer of the section above counts for all of it. */
    private final boolean[] skyFloor = new boolean[27];

    Table table;
    Info[] infos;
    RenderSectionRegion region;
    int bx, by, bz;
    final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), beside = new BlockPos.MutableBlockPos();
    final Tints tints = new Tints();
    private final Fluids fluids = new Fluids(this);
    private final Vis vis = new Vis();
    final Runs[] runs = {new Runs(), new Runs(), new Runs()};
    /** Per quad number times three plus layer (a pack may draw one block's quad elsewhere than another's): its number in this section plus one. */
    private int[] slot = new int[4096];
    private int[] slotsUsed = new int[256];
    private int slotCount;
    boolean sides;
    /** Leaves leave out the sides they share with other leaves (terrain.leafCull). Not what the game does. */
    private boolean thin;
    /** Sides left out for that reason in this section. */
    int shared;
    private boolean direct;

    // ---- answers about two blocks next to each other, kept between sections
    private Table answersOf;
    private int answersAt;
    private final long[] answers = new long[8192];

    // ---- brightness per side
    private CardinalLighting lighting;
    /** For the sixteen ways four blocks can be dark or bright around a corner, times the shade of each side. */
    private final int[] corner = new int[6 * 16], flat = new int[6];
    private static final int[] CORNER_BYTE = new int[16];

    static {
        for (int i = 0; i < 16; i++) {
            float sum = ((i & 1) != 0 ? 1.0F : 0.2F) + ((i & 2) != 0 ? 1.0F : 0.2F) + ((i & 4) != 0 ? 1.0F : 0.2F) + ((i & 8) != 0 ? 1.0F : 0.2F);
            CORNER_BYTE[i] = channel(sum * 0.25F);
        }
    }

    // ---- one block
    private int self, x, y, z, place;
    private long mask;
    private Info info;
    private int tintKnown, tint;
    private int litKey;
    private BakedQuad quad;
    /** Result of the last lighting: a byte of brightness and two bytes of light for each corner. */
    private int brightness;
    private long light;

    private final SingleThreadedRandomSource random = new SingleThreadedRandomSource(0L);
    private final List<BlockStateModelPart> asked = new ObjectArrayList<>();
    private ModelBlockRenderer blockRenderer;
    private Table rendererOf;

    /** ARGB.as8BitChannel. */
    private static int channel(float v) {
        return net.minecraft.util.Mth.floor(v * 255.0F);
    }

    // ================================================================ reading

    /**
     * @param direct faces may be written straight to where the graphics card draws them from (see {@link Uploads}); nobody can read them back then
     * @param thin terrain.leafCull: false builds exactly what the game builds
     */
    SectionCompiler.Results build(Table table, SectionPos at, RenderSectionRegion region, VertexSorting sorting, SectionBufferBuilderPack buffers, boolean direct, boolean thin) {
        this.direct = direct;
        ShaderBridge.Land land = ShaderBridge.land();
        pack = Records.FREE && land != null;
        moves = pack ? land.moves() : null;
        this.table = table;
        this.thin = thin && table.game.cutoutLeaves;
        shared = 0;
        this.region = region;
        bx = at.minBlockX();
        by = at.minBlockY();
        bz = at.minBlockZ();
        sides = Feature.TERRAIN_FACE_SKIP.on();
        SectionCompiler.Results results = new SectionCompiler.Results();
        try {
            if (!read()) { // nothing but air
                results.visibilitySet.setAll(true);
                return results;
            }
            java.lang.invoke.VarHandle.loadLoadFence();
            infos = table.infos;
            int tags = Mesher.tags;
            if (answersOf != table || answersAt != tags) {
                Arrays.fill(answers, 0L);
                answersOf = table;
                answersAt = tags;
                rendererOf = null;
            }
            shadeOf(region.cardinalLighting());
            lightRules();
            tints.begin(region.level, bx, by, bz);
            blocks(results);
            for (ChunkSectionLayer layer : LAYERS) {
                Runs r = runs[layer.ordinal()];
                if (r.kinds != 0) results.renderedLayers.put(layer, finish(results, layer, r, sorting, buffers));
            }
            results.visibilitySet = vis.resolve(openRows());
            if (Feature.ENTITY_CULL.on()) results.antimatter$solid = walls();
            if (Feature.SAME_MESH.on()) results.antimatter$sum = sum(results);
            return results;
        } catch (Throwable t) {
            results.release();
            throw t;
        } finally {
            tints.end();
            if (helped) {
                helped = false;
                BlockModelLighter.clearCache();
                rip.antimatter.modern.Cube.close(region);
            }
            for (Runs r : runs) r.clear();
            fluids.forget();
            for (int i = 0; i < slotCount; i++) slot[slotsUsed[i]] = 0;
            slotCount = 0;
            asked.clear();
            this.region = null;
        }
    }

    /** What the section looks like, as one number (see {@link rip.antimatter.modern.SameMesh}): from our own memory, which works also when the finished layers are on the graphics card. */
    private long sum(SectionCompiler.Results results) {
        long h = 0x2545F4914F6CDD1DL;
        for (int i = 0; i < runs.length; i++) h = runs[i].kinds == 0 ? h * 31 : runs[i].sum(h * 31 + i + 1);
        for (Direction a : Part.DIRS) for (Direction b : Part.DIRS) h = h * 3 + (results.visibilitySet.visibilityBetween(a, b) ? 1 : 2);
        // the walls are kept with the mesh: a wall that comes or goes without a face that changes is another result too
        if (results.antimatter$solid != null) for (long w : results.antimatter$solid) h = (h ^ w) * 0x9E3779B97F4A7C15L;
        return h == 0 ? 1 : h;
    }

    /** The section holds something that is not ours to build. No failure. */
    static final class Left extends RuntimeException {
        static final Left HERE = new Left();

        private Left() {
            super("left to the game", null, false, false);
        }
    }

    // ---- for shader packs (ShaderBridge.Land): what they want to know about a face, in the bytes the game leaves free
    boolean pack;
    private byte[] moves;
    private final int[] packShade = new int[6];

    /** The layer a pack draws a block state in, or below zero: its own. */
    int moved(int number) {
        byte[] m = moves;
        if (m == null || number >= m.length) return -1;
        return switch (m[number]) {
            case 1 -> 0;
            case 2, 3 -> 1;
            case 4 -> 2;
            default -> -1;
        };
    }

    /** The number of a block state and the place of the block being built, as they stand in a face. */
    long where(int number) {
        return number | (long) (x | y << 4 | z << 8) << 32;
    }

    private static final ChunkSectionLayer[] LAYERS = ChunkSectionLayer.values();

    /** Reads the blocks of the section and two more on each side. False: the section itself is empty. */
    private boolean read() {
        SectionCopy[] sections = region.sections;
        if (sections[13].section == null) return false;
        Arrays.fill(solid, 0);
        Arrays.fill(work, 0);
        Arrays.fill(cover, 0);
        Arrays.fill(wet, 0);
        sea = null;
        int air = table.cell(Blocks.AIR.defaultBlockState());
        for (int i = 0; i < 27; i++) {
            int sx = i % 3, sy = i / 3 % 3, sz = i / 9;
            section(sections[i].section, air, sx, sy, sz);
        }
        light();
        return true;
    }

    /** The marks of a state for the rows it stands in. */
    private long marks(Info i) {
        if (i.fluid && sea == null) sea = i.liquid;
        int v = i.cell;
        return v >>> 28 & 1 | (long) (v >>> 29 & 1) << 16 | (long) (v >>> 30 & 1) << 32 | (i.fluid && !i.asks && i.liquid == sea ? 1L << 48 : 0);
    }

    private void section(PalettedContainer<BlockState> container, int air, int sx, int sy, int sz) {
        // the part of this section that is needed, in blocks of the section
        int x0 = sx == 0 ? 14 : 0, x1 = sx == 2 ? 2 : 16, y0 = sy == 0 ? 14 : 0, y1 = sy == 2 ? 2 : 16, z0 = sz == 0 ? 14 : 0, z1 = sz == 2 ? 2 : 16;
        int base = (sy * 16 - 14) * LAYER + (sz * 16 - 14) * WIDE + sx * 16 - 14, shift = sx * 16 - 14;
        boolean middle = sx == 1 && sy == 1 && sz == 1;
        int one = air;
        long oneMark = 0;
        int[] pal = null, c = cells;
        long[] raw = null, mark = null;
        int bits = 0;
        if (container != null) {
            PalettedContainer.Data<BlockState> data = container.data;
            Palette<BlockState> p = data.palette();
            BitStorage storage = data.storage();
            bits = storage.getBits();
            if (bits == 0) {
                Info i = table.info(p.valueFor(0));
                one = i.cell;
                oneMark = marks(i);
            } else {
                raw = storage.getRaw();
                if (!(p instanceof GlobalPalette<?>)) {
                    int n = p.getSize();
                    if (palette.length < n) {
                        palette = new int[n];
                        marks = new long[n];
                    }
                    pal = palette;
                    mark = marks;
                    for (int i = 0; i < n; i++) {
                        Info k = table.info(p.valueFor(i));
                        pal[i] = k.cell;
                        mark[i] = marks(k);
                    }
                }
            }
        }
        if (raw == null) {
            long row = oneMark * ((1 << x1 - x0) - 1 << x0);
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    int at = base + y * LAYER + z * WIDE;
                    Arrays.fill(c, at + x0, at + x1, one);
                    if (row != 0) row((at + x0) / WIDE, row, shift, middle);
                }
            }
            return;
        }
        if (bits == 4) { // up to 16 states: a row of blocks is one number
            for (int y = y0; y < y1; y++) {
                for (int z = z0; z < z1; z++) {
                    int at = base + y * LAYER + z * WIDE;
                    long w = raw[y << 4 | z] >>> x0 * 4, m = 0;
                    for (int x = x0; x < x1; x++, w >>>= 4) {
                        int id = (int) w & 15;
                        c[at + x] = pal[id];
                        m |= mark[id] << x;
                    }
                    row((at + x0) / WIDE, m, shift, middle);
                }
            }
            return;
        }
        int each = 64 / bits, mul = (1 << 20) / each + 1;
        long low = (1L << bits) - 1;
        for (int y = y0; y < y1; y++) {
            for (int z = z0; z < z1; z++) {
                int at = base + y * LAYER + z * WIDE, first = y << 8 | z << 4 | x0;
                int word = first * mul >>> 20, left = each - (first - word * each);
                long w = raw[word] >>> (each - left) * bits, m = 0;
                for (int x = x0; x < x1; x++) {
                    if (left == 0) {
                        w = raw[++word];
                        left = each;
                    }
                    int id = (int) (w & low);
                    w >>>= bits;
                    left--;
                    if (pal != null) {
                        c[at + x] = pal[id];
                        m |= mark[id] << x;
                    } else {
                        Info i = table.byGameId(id);
                        c[at + x] = i.cell;
                        m |= marks(i) << x;
                    }
                }
                row((at + x0) / WIDE, m, shift, middle);
            }
        }
    }

    private void row(int r, long m, int shift, boolean middle) {
        int s = (int) m & 0xFFFF, w = (int) (m >>> 48);
        solid[r] |= shift < 0 ? s >>> -shift : s << shift;
        wet[r] |= shift < 0 ? w >>> -shift : w << shift;
        if (middle) {
            work[r] = ((int) (m >>> 16) & 0xFFFF) << shift;
            cover[r] = ((int) (m >>> 32) & 0xFFFF) << shift;
        }
    }

    // ================================================================ light

    /** The light data of the 27 sections, looked up the way the game does for every single block. */
    private void light() {
        LevelLightEngine engine = region.lightEngine;
        if (asks = engine == null) return;
        var block = engine.blockEngine;
        var sky = engine.skyEngine;
        asks = !own(block, engine.getLayerListener(LightLayer.BLOCK), BlockLightEngine.class) || !own(sky, engine.getLayerListener(LightLayer.SKY), SkyLightEngine.class);
        if (asks) return;
        var blocks = block == null ? null : block.storage.visibleSectionData;
        var skies = sky == null ? null : (SkyLightSectionStorage.SkyDataLayerStorageMap) (Object) sky.storage.visibleSectionData;
        for (int i = 0; i < 27; i++) {
            int sx = region.minSectionX + i % 3, sy = region.minSectionY + i / 3 % 3, sz = region.minSectionZ + i / 9;
            long node = SectionPos.asLong(sx, sy, sz);
            DataLayer d = blocks == null ? null : blocks.getLayer(node);
            blockLight[i] = d == null ? null : d.data;
            blockFlat[i] = d == null ? 0 : d.defaultValue;
            skyLight[i] = null;
            skyFloor[i] = false;
            if (skies == null) {
                skyFlat[i] = 0;
                continue;
            }
            int top = skies.topSections.get(SectionPos.getZeroNode(sx, sz));
            skyFlat[i] = 15;
            if (top == skies.currentLowestY || sy >= top) continue;
            d = skies.getLayer(node);
            for (int y = sy + 1; d == null && y < top; y++) {
                d = skies.getLayer(SectionPos.asLong(sx, y, sz));
                skyFloor[i] = true;
            }
            if (d == null) continue;
            skyLight[i] = d.data;
            skyFlat[i] = d.defaultValue;
        }
    }

    /** Whether the game answers with its own engine for this layer, or has none. Another mod's keeps its light elsewhere: then every cell is asked for the way the game does. */
    private static boolean own(LightEngine<?, ?> engine, LayerLightEventListener says, Class<?> game) {
        return engine == null ? says == LayerLightEventListener.DummyLightLayerEventListener.INSTANCE : says == engine && engine.getClass() == game;
    }

    /** Light of the block (bits 16 to 19) and the sky (20 to 23) without what the block itself gives. */
    private int raw(int i) {
        if (Lamps.LIGHT) {
            beside.set(bx + i % WIDE - 2, by + i / LAYER - 2, bz + i / WIDE % WIDE - 2);
            int p = LightCoordsUtil.BrightnessGetter.DEFAULT.packedBrightness(region, beside), l = cell(p);
            if (coords(l) != p) throw Left.HERE; // finer than the game's sixteen steps: a light somebody carries
            return l;
        }
        if (asks) {
            beside.set(bx + i % WIDE - 2, by + i / LAYER - 2, bz + i / WIDE % WIDE - 2);
            return region.getBrightness(LightLayer.BLOCK, beside) << 16 | region.getBrightness(LightLayer.SKY, beside) << 20;
        }
        int s = SECTION[i], n = INSIDE[i];
        byte[] b = blockLight[s];
        int block = b == null ? blockFlat[s] : b[n >> 1] >> ((n & 1) << 2) & 15;
        b = skyLight[s];
        if (skyFloor[s]) n &= 255;
        int sky = b == null ? skyFlat[s] : b[n >> 1] >> ((n & 1) << 2) & 15;
        return block << 16 | sky << 20;
    }

    /** A cell with its light, which is looked up when first needed. */
    int lit(int i) {
        int v = cells[i];
        return (v & LIT) != 0 ? v : fill(i, v);
    }

    private int fill(int i, int v) {
        int l = raw(i);
        if (v < 0) l = infos[v & 0xFFFF].asks ? asked(infos[v & 0xFFFF], l, i) : given(infos[v & 0xFFFF], l);
        if ((v & ODD) != 0) {
            Info s = infos[v & 0xFFFF];
            if (s.shadeAtPlace) {
                float f = shade(s, i);
                if (f == 1.0F) v = v & ~ODD | BRIGHT;
                else if (f == 0.2F) v &= ~ODD;
            }
        }
        return cells[i] = v | l | LIT;
    }

    private static int own(Info s, int light) {
        return s.emissive ? 15 << 16 | 15 << 20 : given(s, light);
    }

    /**
     * The light of a cell for what stands around it. A block may draw itself at full brightness (an active sculk sensor, magma), but it lights nothing more than its light level says.
     * The game gives its neighbours the full brightness too: the walls of a hole with a sensor in it shine, and everything around them is black.
     */
    private static int given(Info s, int light) {
        return (light >> 16 & 15) < s.emission ? light & 15 << 20 | s.emission << 16 : light;
    }

    /** Light of a cell with a block that may give another one at each place, for what stands around it. */
    private int asked(Info s, int light, int i) {
        beside.set(bx + i % WIDE - 2, by + i / LAYER - 2, bz + i / WIDE % WIDE - 2);
        int e = s.state.getLightEmission(region, beside);
        return (light >> 16 & 15) < e ? light & 15 << 20 | e << 16 : light;
    }

    private float shade(Info s, int i) {
        if (!s.shadeAtPlace) return s.shade;
        return s.state.getShadeBrightness(region, beside.set(bx + i % WIDE - 2, by + i / LAYER - 2, bz + i / WIDE % WIDE - 2));
    }

    private float shade(int i) {
        int v = lit(i);
        return (v & ODD) != 0 ? shade(infos[v & 0xFFFF], i) : (v & BRIGHT) != 0 ? 1.0F : 0.2F;
    }

    /** Another mod has a say in how bright a place is (LambDynamicLights): then it is asked wherever the game asks. Without this its light was missing in our sections. */
    private static final class Lamps {
        static final boolean LIGHT = light();

        private static boolean light() {
            String who = rip.antimatter.core.Solo.alone() ? null : rip.antimatter.core.ForeignPatches.text(rip.antimatter.core.ForeignPatches.hits("net.minecraft.util.LightCoordsUtil$BrightnessGetter", java.util.Set.of()));
            if (who != null) rip.antimatter.core.Log.info("Section compiler: " + who + " lights the land, sections with its light are built by the game");
            return who != null;
        }
    }

    /** The other way round. */
    static int cell(int coords) {
        return coords & 0xF00000 | (coords & 0xF0) << 12;
    }

    /** The game's form of the light in a cell: four bits each, shifted by 4 and 20. */
    static int coords(int cell) {
        return cell & 0xF00000 | cell >>> 12 & 0xF0;
    }

    /** Light of a cell for the block being built: with what that block gives, not the one in the cell. */
    private int coordsFor(Info s, int i) {
        int v = lit(i);
        if (v < 0) v = raw(i);
        return coords(s.asks && s.state.isEmissiveRendering(region, pos) ? 15 << 16 | 15 << 20 : s.glows ? own(s, v & 0xFF0000) : v);
    }

    /** Two bytes, block and sky, as they stand in a face. */
    static int bytes(int coords) {
        return coords & 0xFF | coords >>> 8 & 0xFF00;
    }

    // ================================================================ blocks

    /** For modern/Unseen: the blocks nobody can look through, one bit each. */
    private long[] walls() {
        long[] bits = null;
        int last = -1, count = 0;
        boolean wall = false;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                int r = (y + 2) * WIDE + z + 2, row = solid[r] >>> 2 & 0xFFFF;
                for (int w = row; w != 0; w &= w - 1) {
                    int x = Integer.numberOfTrailingZeros(w), id = cells[r * WIDE + x + 2] & 0xFFFF;
                    if (id != last) {
                        last = id;
                        wall = Solid.wall(infos[id].state);
                    }
                    if (!wall) row &= ~(1 << x);
                }
                if (row == 0) continue;
                if (bits == null) bits = new long[64];
                bits[y << 2 | z >> 2] |= (long) row << ((z & 3) << 4);
                count += Integer.bitCount(row);
            }
        }
        return count == 4096 ? Solid.FULL : bits;
    }

    private int openRows() {
        int full = 0;
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                int s = solid[(y + 2) * WIDE + z + 2] >>> 2 & 0xFFFF;
                full += Integer.bitCount(s);
                vis.open[y << 4 | z] = ~s & 0xFFFF;
            }
        }
        return full;
    }

    private void blocks(SectionCompiler.Results results) {
        if (slot.length < table.quadCount * 3) slot = new int[table.quadCount * 6];
        for (int z = 0; z < 16; z++) {
            for (int y = 0; y < 16; y++) {
                int r = (y + 2) * WIDE + z + 2, w = work[r];
                if (w == 0) continue;
                int s = solid[r];
                w &= ~(cover[r] & s << 1 & s >>> 1 & solid[r - WIDE] & solid[r + WIDE] & solid[r - 1] & solid[r + 1]);
                int f = wet[r];
                f &= f << 1 & f >>> 1 & wet[r - WIDE] & wet[r + WIDE] & wet[r - 1] & wet[r + 1];
                for (; w != 0; w &= w - 1) {
                    int bit = Integer.numberOfTrailingZeros(w), x = bit - 2;
                    self = r * WIDE + bit;
                    // deep water: every neighbor holds the same fluid, and there is nothing else in the block
                    if ((f >> bit & 1) != 0 && infos[cells[self] & 0xFFFF].bare && !infos[cells[self] & 0xFFFF].left) continue;
                    this.x = x;
                    this.y = y;
                    this.z = z;
                    block(results);
                }
            }
        }
    }

    private void block(SectionCompiler.Results results) {
        Info s = info = infos[cells[self] & 0xFFFF];
        if (s.left) throw Left.HERE;
        pos.set(bx + x, by + y, bz + z);
        if (s.blockEntity) {
            BlockEntity e = region.getBlockEntity(pos);
            if (e != null) results.blockEntities.add(e);
        }
        place = Runs.place(x, y, z);
        mask = 1L << x | 1L << 16 + y | 1L << 32 + z;
        if (s.fluid) fluids.render(s, self, x, y, z, place, mask);
        if (!s.model) return;
        tintKnown = -1;
        litKey = -1;
        if (s.foreign) help();
        else if (s.slanted) lighter.reset();
        if (s.foreign) {
            foreign(s);
            return;
        }
        if (s.offset) {
            Vec3 o = s.state.getOffset(pos);
            place = near(z + (float) o.z) << 16 | near(y + (float) o.y) << 8 | near(x + (float) o.x);
            mask = 0;
        }
        switch (s.how) {
            case Info.ONE -> {
                if (thin && s.leaf != null) leaf(s);
                else part(s.one, smooth(s, s.one));
            }
            case Info.PICK -> {
                Part p = s.pick[s.pick.length == 1 ? 0 : pick(s.state.getSeed(pos), s.pick.length)];
                part(p, smooth(s, p));
            }
            case Info.MANY -> {
                random.setSeed(s.state.getSeed(pos));
                long seed = random.nextLong();
                Part[][] many = s.many;
                boolean smooth = false;
                for (int k = 0; k < many.length; k++) {
                    Part[] of = many[k];
                    Part p = of[of.length == 1 ? 0 : pick(seed, of.length)];
                    if (k == 0) smooth = smooth(s, p);
                    part(p, smooth);
                }
            }
            default -> ask(s);
        }
    }

    /** SectionBufferBuilder.packPositionChannel. */
    private static int near(float f) {
        return Math.round(f * 15.0F) + 7 & 0xFF;
    }

    private boolean smooth(Info s, Part first) {
        return table.smooth && s.emission == 0 && first.smooth;
    }

    private int pick(long seed, int of) {
        random.setSeed(seed);
        return random.nextInt(of);
    }

    /** A model that is neither fixed nor a simple choice: it names its parts itself. */
    private void ask(Info s) {
        random.setSeed(s.state.getSeed(pos));
        asked.clear();
        s.game.collectParts(random, asked);
        boolean smooth = false;
        for (int k = 0; k < asked.size(); k++) if (table.part(asked.get(k), s.solidLayer) == null) {
            foreign(s);
            return;
        }
        for (int k = 0; k < asked.size(); k++) {
            Part p = table.part(asked.get(k), s.solidLayer);
            if (k == 0) smooth = smooth(s, p);
            part(p, smooth);
        }
    }

    /** Built by the game's own block renderer, face by face into the same runs. */
    private void foreign(Info s) {
        if (rendererOf != table) {
            blockRenderer = new ModelBlockRenderer(table.smooth, true, table.game.blockColors);
            rendererOf = table;
        }
        blockRenderer.tesselateBlock((fx, fy, fz, quad, q) -> foreignFace(s, fx, fy, fz, quad, q), x, y, z, region, pos, s.state, s.game, s.state.getSeed(pos));
    }

    private void foreignFace(Info s, float fx, float fy, float fz, BakedQuad quad, QuadInstance q) {
        int layer = s.solidLayer ? 0 : quad.materialInfo().layer().ordinal(), bright = 0;
        Runs r = runs[layer];
        long record = r.draft(), l = 0;
        for (int k = 0; k < 4; k++) {
            var v = quad.position(k);
            Records.corner(record, k, v.x(), v.y(), v.z(), quad.packedUV(k));
            org.lwjgl.system.MemoryUtil.memPutInt(record + k * 32L + 20, net.minecraft.util.ARGB.toABGR(quad.bakedColors().color(k)));
        }
        int kind = r.same(record, quad.direction().ordinal() | quad.materialInfo().hashCode() << 3);
        record = r.kind[kind];
        for (int k = 0; k < 4; k++) {
            l |= (long) (bytes(q.getLightCoordsWithEmission(k, quad.materialInfo().lightEmission())) & 0xFFFF) << 16 * k;
            bright |= (q.getBrightness(k) & 255) << 8 * k;
        }
        place = near(fz) << 16 | near(fy) << 8 | near(fx);
        mask = 0;
        brightness = bright;
        light = l;
        int color = net.minecraft.util.ARGB.toABGR(q.getColor());
        boolean keep = !sides || layer == 2;
        r.face(keep ? FaceOrder.FREE : Records.side(record), place | (color >>> 24 & 255L) << 32 | (long) color << 40, brightness & 0xFFFFFFFFL | light << 32, light >>> 32 | (long) kind << 32, 0L);
        if (sides) r.measure(record, layer == 2 ? 0 : Records.side(record), place);
    }

    // ---------------------------------------------------------------- faces of one part

    private void part(Part p, boolean smooth) {
        int[] from = p.from;
        for (int d = 0; d < 6; d++) {
            int a = from[d], b = from[d + 1];
            if (a == b) continue;
            int next = self + OFF[d];
            if (!shows(info, cells[next], d)) continue;
            if (smooth) {
                for (int q = a; q < b; q++) smoothFace(p, q);
            } else {
                int l = coordsFor(info, next);
                for (int q = a; q < b; q++) flatFace(p, q, l);
            }
        }
        for (int q = from[6], b = from[7]; q < b; q++) {
            if (smooth) smoothFace(p, q);
            else flatFace(p, q, coordsFor(info, inFront(p.meta[q]) ? self + OFF[p.meta[q] & 7] : self));
        }
    }

    /** A leaf in a tree: no side towards another leaf, and where one is right behind a side that shows, that side has its gaps filled. */
    private void leaf(Info s) {
        int inside = 0;
        for (int d = 0; d < 6; d++) if (infos[cells[self + OFF[d]] & 0xFFFF].leaf != null) inside |= 1 << d;
        shared += Integer.bitCount(inside);
        if (inside == LeafCulling.ALL) return;
        boolean smooth = smooth(s, s.one);
        for (int d = 0; d < 6; d++) {
            int next = self + OFF[d];
            if ((inside >> d & 1) != 0 || !shows(s, cells[next], d)) continue;
            int variant = LeafCulling.variant(inside, d, bx + x, by + y, bz + z);
            Part p = variant < 0 ? s.one : s.leaf[variant];
            if (smooth) smoothFace(p, p.from[d]);
            else flatFace(p, p.from[d], coordsFor(s, next));
        }
    }

    /** Block.shouldRenderFace. Both answers of a pair of states never change, so they are kept. */
    private boolean shows(Info a, int next, int d) {
        if ((next & SOLID) != 0) return false;
        Info b = infos[next & 0xFFFF];
        int o = d ^ 1;
        if ((b.fullSides >> o & 1) != 0) return false;
        if (b.asks) return Block.shouldRenderFace(region, pos, a.state, b.state, Part.DIRS[d]);
        if (!a.skips && ((b.openSides >> o | a.openSides >> d) & 1) != 0) return true;
        long key = (long) (a.cell & 0xFFFF) << 21 | (long) (next & 0xFFFF) << 5 | d << 2 | (LeavesBlock.cutoutLeaves ? 2 : 0);
        int at = (int) (key * 0x9E3779B97F4A7C15L >>> 51);
        long known = answers[at];
        if ((known & ~1L) == key) return (known & 1) != 0;
        boolean v = Block.shouldRenderFace(a.state, b.state, Part.DIRS[d]);
        answers[at] = v ? key | 1 : key;
        return v;
    }

    /** The face lies on the side of its block, or the block collides as a full cube: it gets the light in front of it. */
    private boolean inFront(int meta) {
        int c = meta >> Part.CUBIC & 3;
        return c == 1 || c == 2 && (info.full == Info.YES || info.full == Info.PLACE && info.state.isCollisionShapeFullBlock(region, pos));
    }

    private void flatFace(Part p, int q, int coords) {
        int m = p.meta[q];
        brightness = enhanced ? theirFlat(p)[q] : flat[m >> Part.SHADE & 7] * 0x01010101;
        light = bytes(coords) * 0x0001000100010001L;
        litKey = -1;
        put(p, q, m);
    }

    private void smoothFace(Part p, int q) {
        int m = p.meta[q], front = inFront(m) ? 1 : 0;
        quad = p.quads[q];
        if (enhanced && ((m & Part.INNER) != 0 || info.slanted)) {
            litKey = -1;
            theirLight(p.quads[q]);
        } else if ((m & Part.PARTIAL) != 0) {
            litKey = -1;
            shade(m & 7, front, m >> Part.SHADE & 7, p.weights[q]);
        } else {
            int key = m & 63 | front << 6;
            if (key != litKey) {
                shade(m & 7, front, m >> Part.SHADE & 7, null);
                litKey = key;
            }
        }
        put(p, q, m);
    }

    private final net.minecraft.client.renderer.block.BlockModelLighter lighter = new net.neoforged.neoforge.client.model.ao.EnhancedBlockModelLighter();
    private final QuadInstance corners = new QuadInstance();
    private boolean enhanced, helped;

    /** NeoForge's light and its block renderer ask for blocks and light one by one: arrays answer them, from the first block of the section that needs it. */
    private void help() {
        if (helped) return;
        helped = true;
        rip.antimatter.modern.Cube.open(SectionPos.of(bx >> 4, by >> 4, bz >> 4), region);
        BlockModelLighter.enableCaching();
    }

    /** NeoForge's setting: light of slanted and partial faces by its own rules or by the game's. */
    private void lightRules() {
        boolean e = net.neoforged.neoforge.client.config.NeoForgeClientConfig.INSTANCE.enhancedLighting.getAsBoolean();
        if (e != enhanced) {
            enhanced = e;
            rendererOf = null;
        }
        lighter.reset();
    }

    /** Without smooth light a quad is as bright everywhere in a world, and NeoForge says how bright. */
    private int[] theirFlat(Part p) {
        Part.Flat f = p.flat;
        if (f != null && f.of() == lighting) return f.bright();
        int[] all = new int[p.quads.length];
        help();
        for (int q = 0; q < all.length; q++) {
            lighter.prepareQuadFlat(region, info.state, pos, 0, p.quads[q], corners);
            for (int k = 0; k < 4; k++) all[q] |= (corners.getBrightness(k) & 255) << 8 * k;
        }
        p.flat = new Part.Flat(lighting, all);
        return all;
    }

    private void theirLight(BakedQuad quad) {
        help();
        lighter.prepareQuadAmbientOcclusion(region, info.state, pos, quad, corners);
        int bright = 0;
        long l = 0;
        for (int k = 0; k < 4; k++) {
            bright |= (corners.getBrightness(k) & 255) << 8 * k;
            l |= (long) (bytes(corners.getLightCoords(k)) & 0xFFFF) << 16 * k;
        }
        brightness = bright;
        light = l;
    }

    private void put(Part p, int q, int m) {
        int t = m >> Part.TINT & 255, color = -1;
        if (t != 0) {
            if (t != tintKnown) {
                tint = tint(t - 1);
                tintKnown = t;
            }
            color = tint;
        }
        int glow = m >>> Part.GLOW;
        if (glow != 0) {
            long l = light, out = 0;
            for (int k = 0; k < 64; k += 8) out |= Math.max(l >>> k + 4 & 15, glow) << k + 4;
            light = out;
            litKey = -1;
        }
        put(p.id[q], p.record[q], m >> Part.LAYER & 3, m >> Part.SIDE & 15, color, m >> Part.SHADE & 7);
    }

    /** One finished face: position, color (red lowest), brightness and light of the corners, number of its quad. */
    private void put(int id, long record, int layer, int side, int color, int shade) {
        long more = 0;
        if (pack) {
            int elsewhere = moved(info.number);
            if (elsewhere >= 0) layer = elsewhere;
            more = where(info.number) | (long) packShade[shade] << 48;
        }
        Runs r = runs[layer];
        int key = id * 3 + layer;
        if (key >= slot.length) slot = Arrays.copyOf(slot, key * 2); // a model that names its parts itself may bring new quads in the middle of a section
        int k = slot[key] - 1;
        if (k < 0) {
            k = r.use(record);
            slot[key] = k + 1;
            if (slotCount == slotsUsed.length) slotsUsed = Arrays.copyOf(slotsUsed, slotCount * 2);
            slotsUsed[slotCount++] = key;
        }
        boolean keep = !sides || layer == 2;
        r.face(keep ? FaceOrder.FREE : side, place | (color >>> 24 & 255L) << 32 | (long) color << 40, brightness & 0xFFFFFFFFL | light << 32, light >>> 32 | (long) k << 32, more);
        // along a diagonal the nearest face is not the one with the outermost x and z, so those are measured one by one
        if (mask != 0 && (keep || side < FaceOrder.DIAGONAL)) r.seen[k] |= mask;
        else if (sides) r.measure(record, layer == 2 ? 0 : side, place);
    }

    private int tint(int index) {
        Tints.Source[] all = info.tints;
        return index >= all.length ? -1 : color(all[index], info.state, x, y, z);
    }

    /** The color of a source at a block, red lowest. */
    int color(Tints.Source t, BlockState state, int x, int y, int z) {
        int c = switch (t.how()) {
            case Tints.FIXED -> t.color();
            case Tints.BLEND -> tints.blend(t.color(), x, y + t.dy(), z);
            default -> t.game().colorInWorld(state, region, pos);
        };
        return net.minecraft.util.ARGB.toABGR(c);
    }

    // ================================================================ smooth light

    private void shadeOf(CardinalLighting l) {
        if (lighting == l) return;
        lighting = l;
        for (int d = 0; d < 6; d++) {
            float f = l.byFace(Part.DIRS[d]);
            flat[d] = channel(f) & 255;
            packShade[d] = Math.clamp(Math.round(f * 255), 1, 255);
            for (int i = 0; i < 16; i++) corner[d * 16 + i] = scaled(CORNER_BYTE[i], f);
        }
    }

    /** QuadInstance.scaleBrightness. */
    private static int scaled(int b, float f) {
        return Math.clamp((int) ((short) b * f), 0, 255);
    }

    private static int bright(int a, int b, int c, int d) {
        return a >>> 26 & 1 | b >>> 25 & 2 | c >>> 24 & 4 | d >>> 23 & 8;
    }

    /** BlockModelLighter.prepareQuadAmbientOcclusion: brightness and light of the four corners, from the eight blocks around the face and the one in front. */
    private void shade(int d, int front, int side, float[] w) {
        int[] s = SIDES[d], at = CORNER[d], c = cells;
        int o = OFF[d], base = front != 0 ? self + o : self, s0 = s[0], s1 = s[1], s2 = s[2], s3 = s[3];
        int a0 = lit(base + s0), a1 = lit(base + s1), a2 = lit(base + s2), a3 = lit(base + s3);
        int t0 = enhanced ? a0 : c[base + s0 + o], t1 = enhanced ? a1 : c[base + s1 + o], t2 = enhanced ? a2 : c[base + s2 + o], t3 = enhanced ? a3 : c[base + s3 + o];
        int i02 = ((t2 | t0) & THIN) != 0 ? base + s0 + s2 : base + s0, i03 = ((t3 | t0) & THIN) != 0 ? base + s0 + s3 : base + s0;
        int i12 = ((t2 | t1) & THIN) != 0 ? base + s1 + s2 : enhanced ? base + s1 : base + s0, i13 = ((t3 | t1) & THIN) != 0 ? base + s1 + s3 : enhanced ? base + s1 : base + s0;
        int a02 = lit(i02), a03 = lit(i03), a12 = lit(i12), a13 = lit(i13), dark = lit(base), open = front != 0 ? dark : (c[self + o] & SOLID) == 0 ? lit(self + o) : dark;
        boolean odd = ((a0 | a1 | a2 | a3 | a02 | a03 | a12 | a13 | dark) & ODD) != 0;
        if (enhanced && (odd || w != null || front == 0)) {   // rounded once and not twice, and other weights: rare, NeoForge does it itself
            lighter.reset();   // it remembers the sides of the block before
            theirLight(quad);
            return;
        }
        if (w == null && !odd) {
            int differ = a0 ^ a1 | a0 ^ a2 | a0 ^ a3 | a0 ^ a02 | a0 ^ a03 | a0 ^ a12 | a0 ^ a13 | a0 ^ dark;
            if ((differ & (0xFF0000 | BRIGHT) | (a0 ^ open) & 0xFF0000) == 0) {
                brightness = corner[side * 16 + ((a0 & BRIGHT) != 0 ? 15 : 0)] * 0x01010101;
                light = bytes(coords(a0)) * 0x0001000100010001L;
                return;
            }
        }
        int l = coords(open), l0 = coords(a0), l1 = coords(a1), l2 = coords(a2), l3 = coords(a3);
        int c1, c2, c3, c4;
        if (enhanced) {
            c1 = theirBlend(a3, a0, a03, i03 != base + s0, dark);
            c2 = theirBlend(a2, a0, a02, i02 != base + s0, dark);
            c3 = theirBlend(a2, a1, a12, i12 != base + s1, dark);
            c4 = theirBlend(a3, a1, a13, i13 != base + s1, dark);
        } else {
            c1 = blend(l3, l0, coords(a03), l);
            c2 = blend(l2, l0, coords(a02), l);
            c3 = blend(l2, l1, coords(a12), l);
            c4 = blend(l3, l1, coords(a13), l);
        }
        if (w == null) {
            light = (long) bytes(c1) << (at[0] << 4) | (long) bytes(c2) << (at[1] << 4) | (long) bytes(c3) << (at[2] << 4) | (long) bytes(c4) << (at[3] << 4);
            if (!odd) {
                int t = side * 16;
                brightness = corner[t + bright(a3, a0, a03, dark)] << (at[0] << 3) | corner[t + bright(a2, a0, a02, dark)] << (at[1] << 3)
                        | corner[t + bright(a2, a1, a12, dark)] << (at[2] << 3) | corner[t + bright(a3, a1, a13, dark)] << (at[3] << 3);
                return;
            }
        }
        float f = lighting.byFace(Part.DIRS[side]), h = shade(base), h0 = shade(base + s0), h1 = shade(base + s1), h2 = shade(base + s2), h3 = shade(base + s3);
        float b1 = (h3 + h0 + shade(i03) + h) * 0.25F, b2 = (h2 + h0 + shade(i02) + h) * 0.25F, b3 = (h2 + h1 + shade(i12) + h) * 0.25F, b4 = (h3 + h1 + shade(i13) + h) * 0.25F;
        if (w == null) {
            brightness = scaled(channel(b1), f) << (at[0] << 3) | scaled(channel(b2), f) << (at[1] << 3) | scaled(channel(b3), f) << (at[2] << 3) | scaled(channel(b4), f) << (at[3] << 3);
            return;
        }
        int bright = 0;
        long l8 = 0;
        for (int k = 0; k < 4; k++) {
            float w1 = w[k * 4], w2 = w[k * 4 + 1], w3 = w[k * 4 + 2], w4 = w[k * 4 + 3];
            bright |= scaled(channel(Math.clamp(b1 * w1 + b2 * w2 + b3 * w3 + b4 * w4, 0.0F, 1.0F)), f) << (at[k] << 3);
            int sky = (int) ((c1 >> 16 & 255) * w1 + (c2 >> 16 & 255) * w2 + (c3 >> 16 & 255) * w3 + (c4 >> 16 & 255) * w4);
            int block = (int) ((c1 & 255) * w1 + (c2 & 255) * w2 + (c3 & 255) * w3 + (c4 & 255) * w4);
            l8 |= (long) (block & 255 | (sky & 255) << 8) << (at[k] << 4);
        }
        brightness = bright;
        light = l8;
    }

    /** FullFaceCalculator.blend, for four cells: the third one is the corner, which lets light through only when it was looked at. */
    private static int theirBlend(int a, int b, int c, boolean seen, int d) {
        int la = coords(a), lb = coords(b), lc = coords(c), ld = coords(d), block = 0xFFFF, sky = 0xFFFF;
        if ((a & THIN) != 0) {
            block = la & 255;
            sky = la >> 16 & 255;
        }
        if ((b & THIN) != 0) {
            block = Math.min(block, lb & 255);
            sky = Math.min(sky, lb >> 16 & 255);
        }
        if (seen && (c & THIN) != 0) {
            block = Math.min(block, lc & 255);
            sky = Math.min(sky, lc >> 16 & 255);
        }
        if ((d & THIN) != 0) {
            block = Math.min(block, ld & 255);
            sky = Math.min(sky, ld >> 16 & 255);
        }
        if (block == 0xFFFF) block = sky = 0;
        int blocks = Math.max(block, la & 255) + Math.max(block, lb & 255) + Math.max(block, lc & 255) + Math.max(block, ld & 255);
        int skies = Math.max(sky, la >> 16 & 255) + Math.max(sky, lb >> 16 & 255) + Math.max(sky, lc >> 16 & 255) + Math.max(sky, ld >> 16 & 255);
        return blocks >> 2 & 255 | (skies >> 2 & 255) << 16;
    }

    /** LightCoordsUtil.smoothBlend. */
    private static int blend(int a, int b, int c, int d) {
        if (a == d && b == d && c == d) return d;
        if ((d >> 20 & 15) > 2 || (d >> 4 & 15) > 2) {
            if (a == 0) a = d;
            else if ((a & 0xF00000) == 0) a |= d & 0xFF0000;
            if (b == 0) b = d;
            else if ((b & 0xF00000) == 0) b |= d & 0xFF0000;
            if (c == 0) c = d;
            else if ((c & 0xF00000) == 0) c |= d & 0xFF0000;
        }
        return a + b + c + d >> 2 & 0xFF00FF;
    }

    // ================================================================ the finished layer

    private MeshData finish(SectionCompiler.Results results, ChunkSectionLayer layer, Runs r, VertexSorting sorting, SectionBufferBuilderPack buffers) {
        int faces = r.faces(), size = faces * Runs.FACE + r.kinds * Records.QUAD;
        MeshData.DrawState what = new MeshData.DrawState(faces * 4, faces * 6, PrimitiveTopology.QUADS, IndexType.least(faces * 4));
        Uploads uploads = direct && layer != ChunkSectionLayer.TRANSLUCENT ? Uploads.now : null;
        Uploads.Place place = uploads == null ? null : uploads.faces(layer, size);
        if (place != null) {
            try {
                MeshData mesh = new MeshData(null, what);
                r.write(place.address);
                place.written();
                if (sides) mesh.antimatter$faces = r.order(layer == ChunkSectionLayer.CUTOUT);
                mesh.antimatter$place = place;
                return mesh;
            } catch (Throwable t) {
                place.cancel(); // nobody else knows of it yet
                throw t;
            }
        }
        ByteBufferBuilder bytes = buffers.buffer(layer);
        r.write(bytes.reserve(size));
        MeshData mesh = new MeshData(bytes.build(), what);
        if (layer != ChunkSectionLayer.TRANSLUCENT) {
            if (sides) mesh.antimatter$faces = r.order(layer == ChunkSectionLayer.CUTOUT);
            return mesh;
        }
        if (sides) {
            mesh.antimatter$faces = r.around();
            mesh.antimatter$undersides = r.undersides();
        }
        MeshData joined = WaterSheets.join(mesh, layer, bytes);
        if (joined != mesh) {
            mesh = joined;
            if (sides) mesh.antimatter$undersides = Undersides.of(mesh, layer);
        }
        results.transparencyState = mesh.sortQuads(bytes, sorting, layer);
        return mesh;
    }
}
