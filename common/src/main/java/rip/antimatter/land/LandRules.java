package rip.antimatter.land;

import net.minecraft.block.Block;
import net.minecraft.init.Blocks;
import net.minecraft.world.World;
import net.minecraft.world.biome.BiomeGenBase;
import net.minecraft.world.gen.ChunkProviderGenerate;
import net.minecraft.world.gen.NoiseGeneratorPerlin;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;

/**
 * The blocks on top of land from the seed, by the game's own rules for every biome: stone and gravel on windy hills, podzol, coarse earth, the layers of a mesa, ponds in swamps.
 * While they work, biomes change their own fields, and the game's are in use by the world itself. So every worker has copies, and nothing of the game's is ever touched.
 */
final class LandRules {
    private static final Unsafe MEMORY = memory();

    /** What the rules throw dice for is how deep a layer goes, which nobody sees from above. */
    private static final class Steady extends Random {
        @Override public int nextInt(int bound) { return 0; }
        @Override public int nextInt() { return 0; }
        @Override public double nextDouble() { return .5; }
        @Override public float nextFloat() { return .5F; }
        @Override public boolean nextBoolean() { return false; }
    }

    private final Map<Object, Object> copies = new IdentityHashMap<>();
    private final Random dice = new Steady();
    private final World world;
    private final NoiseGeneratorPerlin noise;
    private double[] depths;

    /** @param generator a private one, never the world's */
    LandRules(World world, ChunkProviderGenerate generator) {
        this.world = world;
        NoiseGeneratorPerlin found = null;
        try {
            for (Field f : ChunkProviderGenerate.class.getDeclaredFields()) {
                if (f.getType() != NoiseGeneratorPerlin.class) continue;
                f.setAccessible(true);
                found = (NoiseGeneratorPerlin) f.get(generator);
            }
        } catch (ReflectiveOperationException hidden) {
            throw new IllegalStateException("No noise for the ground", hidden);
        }
        if (found == null) throw new IllegalStateException("No noise for the ground");
        noise = found;
    }

    /** The highest block of every column, z first, as {@link #cover} has found it, and the highest of all. */
    final int[] tops = new int[256];
    int high;

    /** As ChunkProviderGenerate.replaceBlocksForBiome. */
    void cover(int x, int z, Block[] blocks, byte[] data, BiomeGenBase[] biomes) {
        depths = noise.func_151599_a(depths, x * 16, z * 16, 16, 16, .0625, .0625, 1);
        high = 0;
        for (int i = 0; i < 16; i++) {
            for (int j = 0; j < 16; j++) {
                int at = j + i * 16, row = j << 12 | i << 8, y = 255;
                while (y > 0 && air(blocks[row | y])) y--;
                BiomeGenBase biome = biomes[at];
                if (special(biome)) {
                    ((BiomeGenBase) copy(biome)).genTerrainBlocks(world, dice, blocks, data, x * 16 + i, z * 16 + j, depths[at]);
                    y = Math.min(255, y + 48); // the pillars of a mesa
                    while (y > 0 && air(blocks[row | y])) y--;
                } else usual(blocks, data, row, y, biome, depths[at]);
                tops[at] = y;
                high = Math.max(high, y);
            }
        }
    }

    static boolean air(Block b) {
        return b == null || b == Blocks.air;
    }

    /** What the usual rule makes of the highest surface. Only some biomes have another one. */
    private static void usual(Block[] blocks, byte[] data, int row, int y, BiomeGenBase biome, double depth) {
        if (biome.topBlock == null) return;
        int deep = (int) (depth / 3 + 3.125);
        while (y > 0 && blocks[row | y] == Blocks.water) y--;
        if (blocks[row | y] != Blocks.stone || deep <= 0) return;
        boolean top = y >= SEA - 1, gravel = !top && y < SEA - 7 - deep;
        blocks[row | y] = top ? biome.topBlock : gravel ? Blocks.gravel : biome.fillerBlock;
        data[row | y] = (byte) (top ? biome.topBlockMetadata : gravel ? 0 : biome.fillerBlockMetadata);
    }

    private static final int SEA = 63;
    private final Map<BiomeGenBase, Boolean> special = new IdentityHashMap<>();

    /** Whether it has a rule of its own. The rules of a mod may touch anything: of its biomes only the block on top is used. */
    private boolean special(BiomeGenBase biome) {
        Boolean known = special.get(biome);
        if (known != null) return known;
        boolean own = false;
        String name = biome.getClass().getName();
        if (name.indexOf('.') < 0 || name.startsWith("net.minecraft."))
            for (Class<?> c = biome.getClass(); c != BiomeGenBase.class && !own; c = c.getSuperclass())
                for (Method m : c.getDeclaredMethods()) own |= Arrays.equals(m.getParameterTypes(), RULE);
        special.put(biome, own);
        return own;
    }

    private static final Class<?>[] RULE = {World.class, Random.class, Block[].class, byte[].class, int.class, int.class, double.class};

    private Object copy(Object biome) {
        Object own = copies.get(biome);
        if (own != null) return own;
        try {
            own = MEMORY.allocateInstance(biome.getClass());
            copies.put(biome, own);
            for (Class<?> c = biome.getClass(); c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers())) continue;
                    long at = MEMORY.objectFieldOffset(f);
                    Class<?> t = f.getType();
                    if (t == int.class) MEMORY.putInt(own, at, MEMORY.getInt(biome, at));
                    else if (t == boolean.class) MEMORY.putBoolean(own, at, MEMORY.getBoolean(biome, at));
                    else if (t == float.class) MEMORY.putFloat(own, at, MEMORY.getFloat(biome, at));
                    else if (t == double.class) MEMORY.putDouble(own, at, MEMORY.getDouble(biome, at));
                    else if (t == long.class) MEMORY.putLong(own, at, MEMORY.getLong(biome, at));
                    else if (t == byte.class) MEMORY.putByte(own, at, MEMORY.getByte(biome, at));
                    else if (t == short.class) MEMORY.putShort(own, at, MEMORY.getShort(biome, at));
                    else if (t == char.class) MEMORY.putChar(own, at, MEMORY.getChar(biome, at));
                    else if (t.isArray()) MEMORY.putObject(own, at, null); // the layers of a mesa: it makes its own
                    else {
                        Object value = MEMORY.getObject(biome, at);
                        MEMORY.putObject(own, at, value instanceof BiomeGenBase ? copy(value) : value);
                    }
                }
            }
            return own;
        } catch (InstantiationException never) {
            throw new IllegalStateException(never);
        }
    }

    private static Unsafe memory() {
        try {
            Field f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (Unsafe) f.get(null);
        } catch (ReflectiveOperationException hidden) {
            throw new IllegalStateException(hidden);
        }
    }
}
