package rip.antimatter.mesher;

import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.List;

/**
 * One section and a one-block shell around it (18 x 18 x 18), read once from the compile's region. Block states are
 * copied up front; light, shade and the AO edge flags are filled on first use and kept for the whole compile, so every
 * position is asked at most once (vanilla's per-thread cache holds 100 positions and asks the light engine again and
 * again). Every value is what the same vanilla call on the region returns: only where and how often it is asked
 * changes.
 *
 * <p>Index: {@code (y + 1) * 324 + (z + 1) * 18 + (x + 1)} for section-relative x, y, z in -1..16.
 */
final class Snapshot {
    static final int S = 18;
    static final int S2 = S * S;
    static final int N = S2 * S;
    /** Index offset of one step in each direction, by Direction ordinal (down, up, north, south, west, east). */
    static final int[] OFF = {-S2, S2, -S, S, -1, 1};

    final BlockState[] states = new BlockState[N];
    /** StateInfo of every position, looked up once per compile. */
    final StateInfo[] infos = new StateInfo[N];
    private final int[] lightStamp = new int[N];
    private final int[] light = new int[N];
    /** Raw brightness: sky << 8 | block. */
    private final int[] raw = new int[N];
    private final int[] flagStamp = new int[N];
    private final float[] shade = new float[N];
    /** Bit 1: AO edge open (not view blocking or no light block), bit 2: solid render. */
    private final byte[] flags = new byte[N];
    private int epoch;

    RenderChunkRegion region;
    /** The last load holds, inside the section, a state never meshed in a matching verification (StateInfo.checked). */
    boolean unchecked;
    int ox;
    int oy;
    int oz;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    static int idx(int x, int y, int z) {
        return (y + 1) * S2 + (z + 1) * S + (x + 1);
    }

    /** World position of an index (shared mutable: use before the next call). */
    BlockPos pos(int i) {
        return pos.set(ox + IX[i] - 1, oy + IY[i] - 1, oz + IZ[i] - 1);
    }

    /** Index coordinates 0..17 of every index (no divisions on the lazy fills). */
    private static final byte[] IX = new byte[N];
    private static final byte[] IY = new byte[N];
    private static final byte[] IZ = new byte[N];

    static {
        for (int i = 0; i < N; i++) {
            int y = i / S2;
            int r = i - y * S2;
            int z = r / S;
            IX[i] = (byte) (r - z * S);
            IY[i] = (byte) y;
            IZ[i] = (byte) z;
        }
    }

    void load(RenderChunkRegion region, SectionPos sp, int gen) {
        this.region = region;
        this.ox = sp.minBlockX();
        this.oy = sp.minBlockY();
        this.oz = sp.minBlockZ();
        if (++epoch == 0) {
            java.util.Arrays.fill(lightStamp, 0);
            java.util.Arrays.fill(flagStamp, 0);
            epoch = 1;
        }
        directLight = LightRead.OK && prepareLight(region, sp);
        if (!Access.OK || !loadDirect(region, sp)) {
            for (int i = 0; i < N; i++) {
                states[i] = region.getBlockState(pos(i));
            }
        }
        BlockState last = null;
        StateInfo lastInfo = null;
        for (int i = 0; i < N; i++) {
            BlockState st = states[i];
            if (st != last) {
                last = st;
                lastInfo = StateInfo.of(st, gen);
            }
            infos[i] = lastInfo;
        }
        unchecked = interiorUnchecked();
    }

    /**
     * A state inside the section (not only in the shell) has never been meshed in a matching verification. Only the
     * interior counts: a shell block is not meshed by this compile, so a match says nothing about its own quads.
     */
    private boolean interiorUnchecked() {
        StateInfo last = null;
        for (int y = 1; y <= 16; y++) {
            for (int z = 1; z <= 16; z++) {
                int base = y * S2 + z * S;
                for (int x = 1; x <= 16; x++) {
                    StateInfo si = infos[base + x];
                    if (si != last) {
                        if (!si.checked) {
                            return true;
                        }
                        last = si;
                    }
                }
            }
        }
        return false;
    }

    /** Every state inside the section of the last load took part in a matching verification (the shell is left out). */
    void markChecked() {
        StateInfo last = null;
        for (int y = 1; y <= 16; y++) {
            for (int z = 1; z <= 16; z++) {
                int base = y * S2 + z * S;
                for (int x = 1; x <= 16; x++) {
                    StateInfo si = infos[base + x];
                    if (si != last && si != null) {
                        si.checked = true;
                        last = si;
                    }
                }
            }
        }
        unchecked = false;
    }

    /** Reads the region's chunk copies directly; false when a chunk needs vanilla's own lookup (debug world). */
    @SuppressWarnings("unchecked")
    private boolean loadDirect(RenderChunkRegion region, SectionPos sp) {
        Object[] chunks = (Object[]) Access.CHUNKS.get(region);
        int minCx = (int) Access.MIN_X.get(region);
        int minCz = (int) Access.MIN_Z.get(region);
        PalettedContainer<BlockState>[] pcs = new PalettedContainer[27];
        for (int cz = 0; cz < 3; cz++) {
            for (int cx = 0; cx < 3; cx++) {
                int chunkX = sp.x() - 1 + cx;
                int chunkZ = sp.z() - 1 + cz;
                Object rc = chunks[RenderChunkRegion.index(minCx, minCz, chunkX, chunkZ)];
                if ((boolean) Access.DEBUG.get(rc)) {
                    return false;
                }
                List<PalettedContainer<BlockState>> sections = (List<PalettedContainer<BlockState>>) Access.SECTIONS.get(rc);
                LevelChunk wrapped = (LevelChunk) Access.WRAPPED.get(rc);
                for (int sy = 0; sy < 3; sy++) {
                    PalettedContainer<BlockState> pc = null;
                    if (sections != null) {
                        int l = wrapped.getSectionIndexFromSectionY(sp.y() - 1 + sy);
                        if (l >= 0 && l < sections.size()) {
                            pc = sections.get(l);
                        }
                    }
                    pcs[(sy * 3 + cz) * 3 + cx] = pc;
                }
            }
        }
        BlockState air = Blocks.AIR.defaultBlockState();
        PalettedContainer<BlockState> center = pcs[13];
        boolean core = center != null && Bulk.OK && unpackCore(center);
        // Shell reads: each container's storage and palette taken once (PalettedContainer.get reads its volatile data
        // record and recomputes the index on every call); the same palette.valueFor(storage.get(index)) per position.
        boolean bulk = Bulk.OK && shellData(pcs);
        int i = 0;
        for (int y = -1; y <= 16; y++) {
            int sy = (y + 16) >> 4;
            int ly = y & 15;
            for (int z = -1; z <= 16; z++) {
                int cz = (z + 16) >> 4;
                int lz = z & 15;
                int row = (sy * 3 + cz) * 3;
                int rowIndex = ly << 8 | lz << 4;
                if (core && y >= 0 && y < 16 && z >= 0 && z < 16) {
                    // the core row came from the bulk unpack; only the two shell ends are read one by one
                    states[i] = bulk ? shell(row, rowIndex | 15, air) : get(pcs[row], 15, ly, lz, air);
                    states[i + 17] = bulk ? shell(row + 2, rowIndex, air) : get(pcs[row + 2], 0, ly, lz, air);
                    i += 18;
                    continue;
                }
                for (int x = -1; x <= 16; x++) {
                    int k = row + ((x + 16) >> 4);
                    states[i++] = bulk ? shell(k, rowIndex | (x & 15), air) : get(pcs[k], x & 15, ly, lz, air);
                }
            }
        }
        return true;
    }

    private static BlockState get(PalettedContainer<BlockState> pc, int x, int y, int z, BlockState air) {
        return pc == null ? air : pc.get(x, y, z);
    }

    private final net.minecraft.util.BitStorage[] shellStorage = new net.minecraft.util.BitStorage[27];
    @SuppressWarnings("unchecked")
    private final net.minecraft.world.level.chunk.Palette<BlockState>[] shellPalette = new net.minecraft.world.level.chunk.Palette[27];

    @SuppressWarnings("unchecked")
    private boolean shellData(PalettedContainer<BlockState>[] pcs) {
        try {
            for (int k = 0; k < 27; k++) {
                PalettedContainer<BlockState> pc = pcs[k];
                if (pc == null) {
                    shellStorage[k] = null;
                    shellPalette[k] = null;
                    continue;
                }
                Object data = Bulk.DATA.get(pc);
                net.minecraft.util.BitStorage st = (net.minecraft.util.BitStorage) Bulk.STORAGE.invoke(data);
                if (st.getSize() != 4096) {
                    return false;
                }
                shellStorage[k] = st;
                shellPalette[k] = (net.minecraft.world.level.chunk.Palette<BlockState>) Bulk.PALETTE.invoke(data);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private BlockState shell(int k, int index, BlockState air) {
        net.minecraft.util.BitStorage st = shellStorage[k];
        return st == null ? air : shellPalette[k].valueFor(st.get(index));
    }

    // Light of the 27 sections around this one, read the way the light engine's getLightValue reads it.
    private boolean directLight;
    private final net.minecraft.world.level.chunk.DataLayer[] skyLayer = new net.minecraft.world.level.chunk.DataLayer[27];
    private final boolean[] skyFlat = new boolean[27];
    private final int[] skyConst = new int[27];
    private final net.minecraft.world.level.chunk.DataLayer[] blockLayer = new net.minecraft.world.level.chunk.DataLayer[27];

    /**
     * BlockLightSectionStorage.getLightValue and SkyLightSectionStorage.getLightValue(pos, false), section by section
     * instead of position by position: the same map (visibleSectionData, read once per compile), the same layers, the
     * same walk up to the next stored section (whose bottom layer is read) and the same 15 above the top section. False
     * when the engines are not vanilla's (then every position asks the region).
     */
    private boolean prepareLight(RenderChunkRegion region, SectionPos sp) {
        var engine = region.getLightEngine();
        var sky = engine.getLayerListener(LightLayer.SKY);
        var blk = engine.getLayerListener(LightLayer.BLOCK);
        boolean skyDummy = sky == net.minecraft.world.level.lighting.LayerLightEventListener.DummyLightLayerEventListener.INSTANCE;
        boolean blkDummy = blk == net.minecraft.world.level.lighting.LayerLightEventListener.DummyLightLayerEventListener.INSTANCE;
        if (!skyDummy && sky.getClass() != net.minecraft.world.level.lighting.SkyLightEngine.class
                || !blkDummy && blk.getClass() != net.minecraft.world.level.lighting.BlockLightEngine.class) {
            return false;
        }
        if (blkDummy) {
            java.util.Arrays.fill(blockLayer, null);
        } else {
            var storage = ((rip.antimatter.mixin.mesher.LightEngineAccess) blk).antimatter$storage();
            if (storage.getClass() != net.minecraft.world.level.lighting.BlockLightSectionStorage.class) {
                return false;
            }
            var map = ((rip.antimatter.mixin.mesher.LightStorageAccess) storage).antimatter$visible();
            for (int k = 0; k < 27; k++) {
                blockLayer[k] = map.getLayer(SectionPos.asLong(sp.x() + k % 3 - 1, sp.y() + k / 9 - 1, sp.z() + (k / 3) % 3 - 1));
            }
        }
        if (skyDummy) {
            java.util.Arrays.fill(skyLayer, null);
            java.util.Arrays.fill(skyConst, 0);
            return true;
        }
        var storage = ((rip.antimatter.mixin.mesher.LightEngineAccess) sky).antimatter$storage();
        if (storage.getClass() != net.minecraft.world.level.lighting.SkyLightSectionStorage.class) {
            return false;
        }
        var map = ((rip.antimatter.mixin.mesher.LightStorageAccess) storage).antimatter$visible();
        var skyMap = (rip.antimatter.mixin.mesher.SkyMapAccess) map;
        int lowest = skyMap.antimatter$currentLowestY();
        var tops = skyMap.antimatter$topSections();
        for (int k = 0; k < 27; k++) {
            int cx = sp.x() + k % 3 - 1;
            int cy = sp.y() + k / 9 - 1;
            int cz = sp.z() + (k / 3) % 3 - 1;
            long i = SectionPos.asLong(cx, cy, cz);
            int j = cy;
            int top = tops.get(SectionPos.getZeroNode(i));
            skyLayer[k] = null;
            skyFlat[k] = false;
            skyConst[k] = 15;
            if (top != lowest && j < top) {
                net.minecraft.world.level.chunk.DataLayer d = map.getLayer(i);
                if (d == null) {
                    while (d == null) {
                        if (++j >= top) {
                            break;
                        }
                        i = SectionPos.offset(i, net.minecraft.core.Direction.UP);
                        d = map.getLayer(i);
                    }
                    skyFlat[k] = true;
                }
                skyLayer[k] = d;
            }
        }
        return true;
    }

    private final int[] ids = new int[4096];
    private final BlockState[] lut = new BlockState[256];

    /**
     * The section itself in one pass: PalettedContainer.get(x, y, z) is palette.valueFor(storage.get(index)) with
     * index (y << 8 | z << 4 | x); BitStorage.unpack yields the same ids in index order.
     */
    @SuppressWarnings("unchecked")
    private boolean unpackCore(PalettedContainer<BlockState> pc) {
        Object data = Bulk.DATA.get(pc);
        net.minecraft.util.BitStorage storage;
        net.minecraft.world.level.chunk.Palette<BlockState> palette;
        try {
            storage = (net.minecraft.util.BitStorage) Bulk.STORAGE.invoke(data);
            palette = (net.minecraft.world.level.chunk.Palette<BlockState>) Bulk.PALETTE.invoke(data);
        } catch (Throwable t) {
            return false;
        }
        if (storage.getSize() != 4096) {
            return false;
        }
        storage.unpack(ids);
        int n = palette.getSize();
        boolean small = n <= lut.length;
        if (small) {
            for (int k = 0; k < n; k++) {
                lut[k] = palette.valueFor(k);
            }
        }
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                int src = y << 8 | z << 4;
                int dst = idx(0, y, z);
                for (int x = 0; x < 16; x++) {
                    int id = ids[src + x];
                    states[dst + x] = small && id < n ? lut[id] : palette.valueFor(id);
                }
            }
        }
        return true;
    }

    /** PalettedContainer's private data record (storage and palette), read only. */
    static final class Bulk {
        static final boolean OK;
        static final VarHandle DATA;
        static final java.lang.invoke.MethodHandle STORAGE;
        static final java.lang.invoke.MethodHandle PALETTE;

        static {
            VarHandle d = null;
            java.lang.invoke.MethodHandle s = null, p = null;
            boolean ok = false;
            try {
                Class<?> rec = Class.forName("net.minecraft.world.level.chunk.PalettedContainer$Data");
                MethodHandles.Lookup l = MethodHandles.privateLookupIn(PalettedContainer.class, MethodHandles.lookup());
                d = l.findVarHandle(PalettedContainer.class, "data", rec);
                MethodHandles.Lookup lr = MethodHandles.privateLookupIn(rec, MethodHandles.lookup());
                s = lr.findVirtual(rec, "storage", java.lang.invoke.MethodType.methodType(net.minecraft.util.BitStorage.class))
                        .asType(java.lang.invoke.MethodType.methodType(Object.class, Object.class));
                p = lr.findVirtual(rec, "palette", java.lang.invoke.MethodType.methodType(net.minecraft.world.level.chunk.Palette.class))
                        .asType(java.lang.invoke.MethodType.methodType(Object.class, Object.class));
                ok = true;
            } catch (Throwable t) {
                rip.antimatter.core.Log.warn("Mesher: paletted container internals not reachable (" + t + "), states are read one by one");
            }
            DATA = d;
            STORAGE = s;
            PALETTE = p;
            OK = ok;
        }
    }

    /** LevelRenderer.getLightColor(region, stateAt(i), pos(i)). */
    int light(int i) {
        if (lightStamp[i] != epoch) {
            fillLight(i);
        }
        return light[i];
    }

    /**
     * The light at i for a block beside it. A block may draw itself at full brightness (an active sculk sensor, magma), but it lights nothing around it more than its light level says.
     * The game gives its neighbours the full brightness too: the walls of a hole with a sensor in it shine, and everything around them is black.
     */
    int around(int i) {
        int c = light(i);
        if (c != 15728880) return c;
        BlockState st = states[i];
        BlockPos p = pos(i);
        return st.emissiveRendering(region, p) ? rip.antimatter.mesher.Given.light(region, st, p) : c;
    }

    /** Other mods hook LevelRenderer.getLightColor: light colors come from it (per position, like vanilla's AO cache). */
    static volatile boolean lightColorVanilla;

    private void fillLight(int i) {
        BlockPos p = pos(i);
        BlockState st = states[i];
        if (lightColorVanilla) {
            light[i] = net.minecraft.client.renderer.LevelRenderer.getLightColor(region, st, p);
            lightStamp[i] = epoch;
            return;
        }
        int sky;
        int block;
        if (directLight) {
            int y = IY[i];
            int z = IZ[i];
            int x = IX[i];
            // local coordinates -1..16 -> section 0..2 of the 3x3x3 block around this one
            int k = ((y + 15) >> 4) * 9 + ((z + 15) >> 4) * 3 + ((x + 15) >> 4);
            int lx = (x + 15) & 15;
            int ly = (y + 15) & 15;
            int lz = (z + 15) & 15;
            net.minecraft.world.level.chunk.DataLayer d = skyLayer[k];
            sky = d == null ? skyConst[k] : d.get(lx, skyFlat[k] ? 0 : ly, lz);
            d = blockLayer[k];
            block = d == null ? 0 : d.get(lx, ly, lz);
        } else {
            sky = region.getBrightness(LightLayer.SKY, p);
            block = region.getBrightness(LightLayer.BLOCK, p);
        }
        raw[i] = sky << 8 | block;
        int c;
        if (st.emissiveRendering(region, p)) {
            c = 15728880;
        } else {
            int e = st.getLightEmission(region, p);
            c = sky << 20 | (block < e ? e : block) << 4;
        }
        light[i] = c;
        lightStamp[i] = epoch;
    }

    /** Raw brightness at i: sky light << 8 | block light (the light engine's values, before emission). */
    int rawLight(int i) {
        if (lightColorVanilla) {
            BlockPos p = pos(i);
            return region.getBrightness(LightLayer.SKY, p) << 8 | region.getBrightness(LightLayer.BLOCK, p);
        }
        if (lightStamp[i] != epoch) {
            fillLight(i);
        }
        return raw[i];
    }

    /** LevelRenderer.getLightColor(region, state, pos(i)) for a state that need not be the one at i. */
    int lightWith(BlockState state, int i) {
        if (lightStamp[i] != epoch) {
            fillLight(i);
        }
        if (state == states[i]) {
            return light[i];
        }
        BlockPos p = pos(i);
        if (lightColorVanilla) {
            return net.minecraft.client.renderer.LevelRenderer.getLightColor(region, state, p);
        }
        if (state.emissiveRendering(region, p)) {
            return 15728880;
        }
        int r = raw[i];
        int block = r & 0xFF;
        int e = state.getLightEmission(region, p);
        return (r >> 8) << 20 | (block < e ? e : block) << 4;
    }

    private void fillFlags(int i) {
        BlockPos p = pos(i);
        BlockState st = states[i];
        shade[i] = st.getShadeBrightness(region, p);
        int f = 0;
        if (!st.isViewBlocking(region, p) || st.getLightBlock(region, p) == 0) {
            f |= 1;
        }
        StateInfo si = infos[i];
        if (FastCompiler.cullVanilla ? st.isSolidRender(region, p)
                : si.solid == StateInfo.SOLID_YES || (si.solid == StateInfo.SOLID_ASK && st.isSolidRender(region, p))) {
            f |= 2;
        }
        flags[i] = (byte) f;
        flagStamp[i] = epoch;
    }

    /** state.getShadeBrightness(region, pos). */
    float shade(int i) {
        if (flagStamp[i] != epoch) {
            fillFlags(i);
        }
        return shade[i];
    }

    /** !isViewBlocking || getLightBlock == 0 (AO edge). */
    boolean open(int i) {
        if (flagStamp[i] != epoch) {
            fillFlags(i);
        }
        return (flags[i] & 1) != 0;
    }

    /** {@link #open} of the block next to index i in direction d (an ordinal), which may lie outside this snapshot. */
    boolean openBeyond(int i, int d) {
        int x = IX[i], y = IY[i], z = IZ[i];
        int at = d < 2 ? y : d < 4 ? z : x;
        if ((d & 1) == 0 ? at > 0 : at < S - 1) {
            return open(i + OFF[d]);
        }
        net.minecraft.core.Direction dir = net.minecraft.core.Direction.from3DDataValue(d);
        BlockPos p = pos.set(ox + x - 1 + dir.getStepX(), oy + y - 1 + dir.getStepY(), oz + z - 1 + dir.getStepZ());
        BlockState st = region.getBlockState(p);
        return !st.isViewBlocking(region, p) || st.getLightBlock(region, p) == 0;
    }

    boolean solid(int i) {
        if (flagStamp[i] != epoch) {
            fillFlags(i);
        }
        return (flags[i] & 2) != 0;
    }

    /** Whether the light engine's own reads can be done section by section (nothing foreign in them). */
    static final class LightRead {
        static volatile boolean OK = true;
    }

    /** Package-private fields of the region and its chunk copies (read only). */
    static final class Access {
        static final boolean OK;
        static final VarHandle CHUNKS;
        static final VarHandle MIN_X;
        static final VarHandle MIN_Z;
        static final VarHandle SECTIONS;
        static final VarHandle WRAPPED;
        static final VarHandle DEBUG;

        static {
            VarHandle a = null, b = null, c = null, d = null, e = null, f = null;
            boolean ok = false;
            try {
                Class<?> rc = Class.forName("net.minecraft.client.renderer.chunk.RenderChunk");
                MethodHandles.Lookup lr = MethodHandles.privateLookupIn(RenderChunkRegion.class, MethodHandles.lookup());
                a = lr.findVarHandle(RenderChunkRegion.class, "chunks", rc.arrayType());
                b = lr.findVarHandle(RenderChunkRegion.class, "minChunkX", int.class);
                c = lr.findVarHandle(RenderChunkRegion.class, "minChunkZ", int.class);
                MethodHandles.Lookup lc = MethodHandles.privateLookupIn(rc, MethodHandles.lookup());
                d = lc.findVarHandle(rc, "sections", List.class);
                e = lc.findVarHandle(rc, "wrapped", LevelChunk.class);
                f = lc.findVarHandle(rc, "debug", boolean.class);
                ok = true;
            } catch (Throwable t) {
                rip.antimatter.core.Log.warn("Mesher: region internals not reachable (" + t + "), block states are read through the region");
            }
            CHUNKS = a;
            MIN_X = b;
            MIN_Z = c;
            SECTIONS = d;
            WRAPPED = e;
            DEBUG = f;
            OK = ok;
        }
    }
}
