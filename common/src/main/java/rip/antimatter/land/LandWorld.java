package rip.antimatter.land;

import rip.antimatter.machine.Machine;
import com.mojang.blaze3d.platform.NativeImage;
import rip.antimatter.core.Log;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.data.AtlasIds;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.LightLayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.DebugLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.fml.loading.FMLPaths;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

/** What distant land needs to know from Minecraft 26.3 about the world somebody is in. */
final class LandWorld {
    /** How a block looks from far away. {@code tint}: the colour of the biome its texture is multiplied with, the game's or a mod's, or null. {@code tree}: of leaves, a number of {@link LandTree}. */
    record Paint(int kind, int rgb, ColorResolver tint, boolean grassy, int tree) {
        static final int SOLID = 0, SMALL = 1, WATER = 2, LEAVES = 3, TRUNK = 4;

        Paint(int kind, int rgb, ColorResolver tint, boolean grassy) {
            this(kind, rgb, tint, grassy, 0);
        }

        int colour(Biome biome, int x, int z) {
            return tint == null ? rgb : multiply(rgb, tint.getColor(biome, x, z));
        }
    }

    /** A block for each kind of ground (LandKind). */
    static final int[] BLOCKS = new int[16];

    static {
        java.util.Arrays.fill(BLOCKS, Block.getId(Blocks.STONE.defaultBlockState()));
        BLOCKS[LandKind.LEAVES] = Block.getId(Blocks.OAK_LEAVES.defaultBlockState());
        BLOCKS[LandKind.WOOD] = Block.getId(Blocks.OAK_LOG.defaultBlockState());
        BLOCKS[LandKind.ICE] = Block.getId(Blocks.ICE.defaultBlockState());
        BLOCKS[LandKind.DIRT] = Block.getId(Blocks.DIRT.defaultBlockState());
        BLOCKS[LandKind.SNOW] = Block.getId(Blocks.SNOW_BLOCK.defaultBlockState());
        BLOCKS[LandKind.SAND] = Block.getId(Blocks.SAND.defaultBlockState());
        BLOCKS[LandKind.TERRACOTTA] = Block.getId(Blocks.TERRACOTTA.defaultBlockState());
        BLOCKS[LandKind.WATER] = Block.getId(Blocks.WATER.defaultBlockState());
        BLOCKS[LandKind.GRASS] = Block.getId(Blocks.GRASS_BLOCK.defaultBlockState());
        BLOCKS[LandKind.ILLUMINATED] = Block.getId(Blocks.GLOWSTONE.defaultBlockState());
    }

    private final Minecraft mc = Minecraft.getInstance();
    private final ClientLevel level;
    private final ServerLevel own;
    private final Path folder;
    private final Map<BlockState, Paint> paints = new ConcurrentHashMap<>();
    private final ConcurrentLinkedQueue<BlockState> asked = new ConcurrentLinkedQueue<>();
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    /** Which of the numbered folders belongs to the world one is in, as far as this session has found out. */
    private static final Map<String, Integer> FOLDERS = new ConcurrentHashMap<>();
    private final String folderName;

    private LandWorld(ClientLevel level, ServerLevel own, Path folder, String folderName) {
        this.folderName = folderName;
        this.level = level;
        this.own = own;
        this.folder = folder;
    }

    /** Null where there is no horizon: below a ceiling, as in the Nether. */
    static LandWorld open(ClientLevel level) {
        if (!fits(level)) return null;
        Minecraft mc = Minecraft.getInstance();
        var server = mc.getSingleplayerServer();
        ServerLevel own = server == null ? null : server.getLevel(level.dimension());
        ServerData there = mc.getCurrentServer();
        // Neither a world of one's own nor a server: a recording is played. Its land is not kept.
        if (server == null && there == null) return new LandWorld(level, null, null, "");
        // A world opened to the house has another port every time.
        String name = server != null ? "world " + (Land.save == null ? server.getWorldData().getLevelName() : Land.save) : "server " + (there.isLan() ? there.ip.replaceFirst(":\\d+$", "") : there.ip);
        // A client is not told anything about the seed: worlds behind one address have folders with numbers (unsure).
        long seed = own != null ? own.getSeed() : 0;
        String dimension = level.dimension().identifier().toString().replace(':', '_').replace('/', '_');
        String folderName = (server != null ? "world-" : "server-") + Integer.toHexString(name.hashCode()) + "-" + Long.toHexString(seed) + "/" + dimension;
        int number = FOLDERS.getOrDefault(folderName, 0);
        return new LandWorld(level, own, shared0().resolve(folderName + (number == 0 ? "" : "-" + number)), folderName);
    }

    private static Path shared0() {
        return FMLPaths.GAMEDIR.get().resolve(".antimatter").resolve("land");
    }

    /** For everything that is the same in all worlds. */
    Path shared() {
        return shared0();
    }

    Path folder() {
        return folder;
    }

    /** The land can be computed: an own world, whatever makes its chunks. */
    boolean seeded() {
        return own != null && !(own.getChunkSource().getGenerator() instanceof DebugLevelSource);
    }

    /** The game's kind of terrain (data packs and most mods change only its formulas) is asked for its formulas, everything else for its heights. */
    LandGround ground() {
        var generator = own.getChunkSource().getGenerator();
        if (generator.getClass() == NoiseBasedChunkGenerator.class) {
            try {
                return new LandNoise((NoiseBasedChunkGenerator) generator, own.getChunkSource().randomState(), this, own);
            } catch (RuntimeException | LinkageError e) {
                Log.warn("Distant land: the formulas of this world cannot be taken apart, its generator is asked instead (" + e + ")");
            }
        }
        return new LandAsk(generator, own, own.getChunkSource().randomState());
    }

    /** The chunks somebody has been to are on this computer. */
    boolean keepsChunks() {
        return own != null;
    }

    /** One of them, for looking at it ({@link LandFocus}). Any thread. */
    LandSaved.Coming saved(int x, int z) {
        return new LandSaved.Coming(own, x, z);
    }

    void loaded(Consumer<LevelChunk> each) {
        if (mc.player == null) return;
        int r = mc.options.getEffectiveRenderDistance() + 1, cx = mc.player.getBlockX() >> 4, cz = mc.player.getBlockZ() >> 4;
        for (int z = -r; z <= r; z++) {
            for (int x = -r; x <= r; x++) {
                LevelChunk c = chunk(cx + x, cz + z);
                if (c != null) each.accept(c);
            }
        }
    }

    LevelChunk chunk(int x, int z) {
        return level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
    }

    boolean keeps(LevelChunk chunk) {
        return mc.level == level && chunk(chunkX(chunk), chunkZ(chunk)) == chunk;
    }

    int chunkX(LevelChunk chunk) {
        return chunk.getPos().x();
    }

    int chunkZ(LevelChunk chunk) {
        return chunk.getPos().z();
    }

    int low() {
        return level.getMinY();
    }

    int blockLight(BlockPos at) {
        return level.getLightEngine().getLayerListener(LightLayer.BLOCK).getLightValue(at);
    }

    int skyLight(BlockPos at) {
        return level.getLightEngine().getLayerListener(LightLayer.SKY).getLightValue(at);
    }

    static Holder<Biome> biome(LevelChunk chunk, int x, int y, int z) {
        return chunk.getNoiseBiome(x >> 2, y >> 2, z >> 2);
    }

    /**
     * Whether this may be another world than the one the land on disk belongs to. A server does not say which of its worlds one is
     * in, so the first chunks are compared with the land that is there (Land).
     */
    boolean unsure() {
        return own == null && FOLDERS.getOrDefault(folderName, 0) < 7;
    }

    /** It was another one: next time the next folder is opened. */
    void another() {
        FOLDERS.merge(folderName, 1, Integer::sum);
    }

    static String name(Holder<Biome> biome) {
        return biome.unwrapKey().map(k -> k.identifier().toString()).orElse("unknown");
    }

    /** Somebody is waiting for the world: time and threads are free. */
    boolean loading() {
        return mc.gui.screen() instanceof LevelLoadingScreen;
    }

    private int eyeX, eyeY, eyeZ, reach;

    /** Where the eye is, in sections: what the game draws depends on it. */
    void eye(double x, double y, double z) {
        eyeX = (int) Math.floor(x) >> 4;
        eyeY = (int) Math.floor(y) >> 4;
        eyeZ = (int) Math.floor(z) >> 4;
        reach = mc.options.getEffectiveRenderDistance();
    }

    /** The game draws this chunk: it is within its rounded view, not too far below, and the sections its surface lies in are built, in the middle and at two corners. */
    boolean drawn(int x, int z) {
        if (!LandDown.seen(x - eyeX, z - eyeZ, reach)) return false;
        LevelChunk c = chunk(x, z);
        return c != null && top(c, x, z, 8, 8) && top(c, x, z, 0, 0) && top(c, x, z, 15, 15);
    }

    private boolean top(LevelChunk c, int x, int z, int dx, int dz) {
        return built(x * 16 + dx, Math.max(low(), c.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz)), z * 16 + dz);
    }

    /** And everything of it one may look at is built, the ground under water and steep slopes too. */
    boolean whole(int x, int z) {
        LevelChunk c = chunk(x, z);
        if (c == null) return false;
        int low = Integer.MAX_VALUE, high = Integer.MIN_VALUE;
        for (int i = 0; i < 25; i++) {
            int dx = i % 5 * 15 / 4, dz = i / 5 * 15 / 4, y = c.getHeight(Heightmap.Types.WORLD_SURFACE, dx, dz);
            high = Math.max(high, y);
            while (y > low() && !c.getFluidState(pos.set(x * 16 + dx, y, z * 16 + dz)).isEmpty()) y--;
            low = Math.min(low, y);
        }
        for (int s = Math.max(low, low()) >> 4; s <= high >> 4; s++) if (!built(x * 16 + 8, s * 16 + 8, z * 16 + 8)) return false;
        return true;
    }

    private boolean built(int x, int y, int z) {
        return Math.abs((y >> 4) - eyeY) <= LandDown.sections(reach) && mc.levelRenderer.isSectionCompiledAndVisible(pos.set(x, y, z), (long) (mc.options.chunkSectionFadeInTime().get() * 1000));
    }

    /** The view distance the player and the server agree on, in chunks. */
    static int ownChunks() {
        return Minecraft.getInstance().options.getEffectiveRenderDistance();
    }

    /** Tells the server the view distance again (LandNearMixin). */
    static void askChunks() {
        Minecraft.getInstance().options.broadcastOptions();
    }

    /** The game runs as fast as it can. With nobody at the keyboard or another window in front it holds itself back, and slow frames say nothing about the computer. */
    static boolean played() {
        Minecraft mc = Minecraft.getInstance();
        return mc.isWindowActive() && mc.getFramerateLimitTracker().getThrottleReason() == FramerateLimitTracker.FramerateThrottleReason.NONE;
    }

    /** How long a frame may take: as the display shows them or as the player has limited them, between 60 and 165 a second. */
    static long frameGoal() {
        Minecraft mc = Minecraft.getInstance();
        int display = Machine.refreshHz, limit = mc.options.framerateLimit().get();
        return 1_000_000_000L / Math.clamp(Math.min(display > 0 ? display : 60, limit), 60, 165);
    }

    // ---- what a server's land is painted with

    String dimension() {
        return level.dimension().identifier().toString();
    }

    /** This game has the chunk itself. */
    boolean holds(int x, int z) {
        return level.getChunkSource().hasChunk(x, z);
    }

    /** The colour of a block's top without the tint of its biome, -1: not known yet. */
    int colour(String block) {
        Paint p = paint(block);
        return p == null ? -1 : p.rgb();
    }

    /** The player has chosen no resource packs that change the blocks. */
    static boolean ownTextures() {
        for (String pack : Minecraft.getInstance().options.resourcePacks) {
            if (pack.startsWith("file/") || pack.equals("programmer_art") || pack.equals("high_contrast")) return false;
        }
        return true;
    }

    /** By name, as it stands by itself. A block this game does not know looks like stone. Null: ask again later. */
    Paint paint(String block) {
        Identifier id = Identifier.tryParse(block);
        return paint((id == null ? Blocks.STONE : BuiltInRegistries.BLOCK.getOptional(id).orElse(Blocks.STONE)).defaultBlockState());
    }

    /** Null: this game does not know it. */
    Holder<Biome> biome(String name) {
        return biomes.computeIfAbsent(name, n -> {
            Identifier id = Identifier.tryParse(n);
            return id == null ? java.util.Optional.empty() : level.registryAccess().lookupOrThrow(Registries.BIOME).get(ResourceKey.create(Registries.BIOME, id)).map(h -> h);
        }).orElse(null);
    }

    private final Map<String, java.util.Optional<Holder<Biome>>> biomes = new ConcurrentHashMap<>();

    LandGround.Climate climate(String name, int x, int y, int z, int sea) {
        Holder<Biome> h = biome(name);
        if (h == null) return new LandGround.Climate(name, LandPaint.guess(name, .8f, 0x91BD59), 0x3F76E4, false, false);
        Biome b = h.value();
        boolean cold = b.hasPrecipitation() && b.coldEnoughToSnow(new BlockPos(x, y, z), sea);
        return new LandGround.Climate(name, LandPaint.guess(name, b.getBaseTemperature(), b.getGrassColor(x, z)), b.getWaterColor(), cold, cold);
    }

    /** To the server, on the land's own channel. */
    static void send(byte[] payload) {
        LandNet.send(payload);
    }

    // ---- the look of blocks

    /** Any thread. Null when nobody has asked for this block yet: the render thread finds it out in one of the next frames. */
    Paint paint(BlockState state) {
        Paint p = paints.get(state);
        if (p == null) asked.add(state);
        return p;
    }

    /** Render thread: the textures may only be read here, a change of the resource packs takes them away. */
    void learnColours(int most) {
        // While resource packs change, textures go away one after the other.
        if (mc.gui.overlay() != null) return;
        BlockState s;
        while (most > 0 && (s = asked.poll()) != null) {
            if (paints.containsKey(s)) continue;
            most--;
            Paint p;
            try {
                p = look(s);
            } catch (RuntimeException | LinkageError e) {
                p = new Paint(Paint.SOLID, onMap(s), null, false); // a model of a mod that wants a real place
            }
            paints.put(s, p);
        }
    }

    private int onMap(BlockState s) {
        try {
            return s.getMapColor(level, BlockPos.ZERO).col;
        } catch (RuntimeException | LinkageError e) {
            return 0x808080;
        }
    }

    /** Another object after every change of the resource packs. */
    Object models() {
        return mc.getModelManager().getBlockStateModelSet();
    }

    void forgetColours() {
        paints.clear();
        asked.clear();
    }

    /** The light of the sky on the ground. Some worlds have none, and light everything by themselves. */
    int sky() {
        return level.dimensionType().hasSkyLight() ? 15 : 0;
    }

    /** There is a horizon: not below a ceiling, as in the Nether. */
    static boolean fits(ClientLevel level) {
        return !level.dimensionType().hasCeiling();
    }

    private Paint look(BlockState s) {
        FluidState fluid = s.getFluidState();
        if (fluid.is(FluidTags.WATER) && (s.getBlock() instanceof LiquidBlock || !s.is(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP))) return new Paint(Paint.WATER, 0, null, false);
        // Bamboo is solid, but what stands there is a thin stem with leaves on top, not a green pillar of ground.
        boolean bamboo = s.is(Blocks.BAMBOO), snow = s.is(Blocks.SNOW), powder = s.is(Blocks.POWDER_SNOW), leaves = s.is(BlockTags.LEAVES) || bamboo && s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.BAMBOO_LEAVES) != net.minecraft.world.level.block.state.properties.BambooLeaves.NONE;
        // One sinks into powder snow, and yet it is a white block like any other.
        if (!snow && !powder && fluid.isEmpty() && !s.is(BlockTags.BLOCKS_MOTION_IN_HEIGHTMAP)) return new Paint(Paint.SMALL, 0, null, false);
        BlockStateModel model = mc.getModelManager().getBlockStateModelSet().get(s);
        List<BlockStateModelPart> parts = new ArrayList<>();
        model.collectParts(RandomSource.create(42), parts);
        TextureAtlasSprite sprite = model.particleMaterial().sprite();
        int tint = -1;
        BakedQuad top = top(parts, Direction.UP);
        if (top == null) top = top(parts, null);
        if (top != null) {
            sprite = top.materialInfo().sprite();
            tint = top.materialInfo().tintIndex();
        }
        int rgb = mean(sprite.contents());
        ColorResolver which = null;
        var source = tint < 0 ? null : mc.getBlockColors().getTintSource(s, tint);
        if (source != null) {
            Asking asking = new Asking();
            int fixed = source.colorInWorld(s, asking, BlockPos.ZERO);
            which = asking.resolver;
            if (which == null) rgb = multiply(rgb, fixed);
        }
        int kind = leaves ? Paint.LEAVES : s.is(BlockTags.LOGS) || bamboo ? Paint.TRUNK : Paint.SOLID;
        // Leaves lie in their own shade: from far away a tree is darker than its texture.
        if (leaves) rgb = LandPaint.scale(rgb, LandSkin.SHADE);
        int tree = leaves ? LandTree.named(BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath()) : 0;
        if (tree < 0) tree = which == null ? LandTree.coloured(rgb) : LandTree.OAK;
        return new Paint(kind, rgb, which, snow || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM), tree);
    }

    private static BakedQuad top(List<BlockStateModelPart> parts, Direction side) {
        for (BlockStateModelPart part : parts) for (BakedQuad q : part.getQuads(side)) if (q.direction() == Direction.UP) return q;
        return null;
    }

    /** The mean colour of a texture's first picture, without its holes. Light is added, not its square root. */
    private static int mean(SpriteContents s) {
        NativeImage image = s.originalImage;
        int w = Math.min(s.width(), image.getWidth()), h = Math.min(s.height(), image.getHeight()), step = Math.max(1, Math.max(w, h) / 32);
        double r = 0, g = 0, b = 0;
        int n = 0;
        for (int y = 0; y < h; y += step) {
            for (int x = 0; x < w; x += step) {
                int c = image.getPixel(x, y);
                if (c >>> 24 < 64) continue;
                r += (c >> 16 & 255) * (c >> 16 & 255);
                g += (c >> 8 & 255) * (c >> 8 & 255);
                b += (c & 255) * (c & 255);
                n++;
            }
        }
        return n == 0 ? 0x808080 : (int) Math.sqrt(r / n) << 16 | (int) Math.sqrt(g / n) << 8 | (int) Math.sqrt(b / n);
    }

    /** The pictures of the land's skins for the shaders ({@link LandSkin#PICTURES}): where each lies among those of all blocks, one through its mean, how many coarser ones there are. Render thread. */
    static void pictures(float[] out) {
        TextureAtlas atlas = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS);
        int coarser = Minecraft.getInstance().options.mipmapLevels().get();
        java.util.Arrays.fill(out, 0);
        for (int i = 0; i < LandSkin.COUNT; i++) {
            String name = LandSkin.picture(i);
            if (name == null) continue;
            TextureAtlasSprite s = atlas.getSprite(Identifier.withDefaultNamespace("block/" + name));
            if (!s.contents().name().getPath().equals("block/" + name)) continue; // a game without this tree
            int mean = mean(s.contents());
            out[i * 8] = s.getU0();
            out[i * 8 + 1] = s.getV0();
            out[i * 8 + 2] = s.getU1() - s.getU0();
            out[i * 8 + 3] = s.getV1() - s.getV0();
            for (int k = 0; k < 3; k++) out[i * 8 + 4 + k] = (float) (255. / Math.max(8, mean >> 16 - 8 * k & 255) / LandSkin.bright(i));
            out[i * 8 + 7] = coarser;
        }
    }

    /** The picture of a block, see {@link LandSheet#make}. Of one that moves only the first. */
    static int[] picture(String name) {
        TextureAtlasSprite s = Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS).getSprite(Identifier.withDefaultNamespace("block/" + name));
        if (!s.contents().name().getPath().equals("block/" + name)) return null; // a game without this tree
        NativeImage image = s.contents().originalImage;
        int n = Math.min(s.contents().width(), image.getWidth());
        if (n < 1 || image.getHeight() < n) return null;
        int[] out = new int[n * n];
        for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) out[y * n + x] = image.getPixel(x, y);
        return out;
    }

    /** Another object whenever the pictures may be others. */
    static Object picturesOf() {
        return Minecraft.getInstance().getModelManager().getBlockStateModelSet();
    }

    static int multiply(int a, int b) {
        return ((a >> 16 & 255) * (b >> 16 & 255) / 255) << 16 | ((a >> 8 & 255) * (b >> 8 & 255) / 255) << 8 | (a & 255) * (b & 255) / 255;
    }

    /** Remembers which colour of the biome a block asks for. */
    private static final class Asking implements BlockAndTintGetter {
        ColorResolver resolver;

        @Override
        public int getBlockTint(BlockPos at, ColorResolver r) {
            resolver = r;
            return -1;
        }

        @Override
        public CardinalLighting cardinalLighting() {
            return CardinalLighting.DEFAULT;
        }

        @Override
        public LevelLightEngine getLightEngine() {
            return LevelLightEngine.EMPTY;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos at) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos at) {
            return Blocks.AIR.defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos at) {
            return Fluids.EMPTY.defaultFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinY() {
            return -64;
        }
    }
}
