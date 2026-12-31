package ee.vance.antimatter.mesher;

import ee.vance.antimatter.core.Log;
import ee.vance.antimatter.sim.ForeignMixins;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.BiomeColors;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ColorResolver;
import net.minecraft.world.level.biome.Biome;

import java.util.Set;

/**
 * The client level's biome blend during one fast section compile (ClientLevelTintMixin asks {@link #active()} on each
 * tint vanilla's per position cache does not hold yet). Only the three vanilla resolvers, only the level the compile
 * first asks about, only the blend radius the compile started with; anything else is vanilla's loop.
 */
public final class LevelTint extends TintGrid {
    private static final ThreadLocal<LevelTint> ACTIVE = new ThreadLocal<>();
    private static volatile int state;

    private ClientLevel level;
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

    /** The grid of the compile running on this thread, or null. */
    public static LevelTint active() {
        return ACTIVE.get();
    }

    /** Starts the grid for a compile of the section at block origin {@code ox, oy, oz}; false when it stays off. */
    boolean begin(int ox, int oy, int oz) {
        if (!clear()) {
            return false;
        }
        int radius = Minecraft.getInstance().options.biomeBlendRadius().get();
        if (radius <= 0) {
            return false;
        }
        reset(ox, oy, oz, radius);
        level = null;
        ACTIVE.set(this);
        return true;
    }

    void end() {
        ACTIVE.set(null);
        level = null;
        release();
    }

    /** The slot for this call, or -1 when vanilla's loop must answer it. */
    public int slot(ClientLevel lvl, ColorResolver resolver, int radius) {
        if (radius != radius()) {
            return -1;
        }
        if (level != lvl) {
            if (level != null) {
                return -1;
            }
            level = lvl;
        }
        if (resolver == BiomeColors.GRASS_COLOR_RESOLVER) {
            return 0;
        }
        if (resolver == BiomeColors.FOLIAGE_COLOR_RESOLVER) {
            return 1;
        }
        if (resolver == BiomeColors.WATER_COLOR_RESOLVER) {
            return 2;
        }
        return -1;
    }

    @Override
    protected Object biomeAt(int x, int y, int z) {
        return level.getBiome(pos.set(x, y, z)).value();
    }

    @Override
    protected int colorOf(int slot, Object biome, int x, int z) {
        ColorResolver r = slot == 0 ? BiomeColors.GRASS_COLOR_RESOLVER : slot == 1 ? BiomeColors.FOLIAGE_COLOR_RESOLVER : BiomeColors.WATER_COLOR_RESOLVER;
        return r.getColor((Biome) biome, (double) x, (double) z);
    }

    /** No other mod's mixin changes calculateBlockTint (read once). */
    private static boolean clear() {
        int s = state;
        if (s == 0) {
            synchronized (LevelTint.class) {
                s = state;
                if (s == 0) {
                    String who = null;
                    try {
                        who = ForeignMixins.touching("net.minecraft.client.multiplayer.ClientLevel", Set.of("calculateBlockTint"));
                    } catch (Throwable t) {
                        who = "unreadable (" + t + ")";
                    }
                    s = who == null ? 1 : -1;
                    Log.info(who == null ? "terrain.mesher: biome blend samples shared within each section compile"
                            : "terrain.mesher: biome blend left to vanilla, another mod changes it (" + who + ")");
                    state = s;
                }
            }
        }
        return s > 0;
    }
}
