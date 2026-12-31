package ee.vance.antimatter.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;

import java.util.Set;

/**
 * Particle light ({@code particles.light}): every particle looks up its block's light on every frame
 * ({@code Particle.getLightColor}: a new block position, a chunk check, the block state and both light layers), and
 * particles crowd into the same blocks (smoke columns, spawners, splashes). Nothing changes the world while the
 * particle pass draws (light updates, block changes and chunk loads all run on this thread before or after it), so
 * within one {@code ParticleEngine.render} call the value per block is fixed: the first particle in a block computes
 * it with vanilla's own calls, the others read it back. The table is emptied at the start of every pass.
 */
public final class ParticleLight {
    public static long lookups;
    public static long computed;
    private static boolean active;
    private static ClientLevel level;
    private static int ready;
    private static long[] keys = new long[1 << 12];
    private static int[] values = new int[1 << 12];
    private static int[] stamps = new int[1 << 12];
    private static int stamp = 1;
    private static int count;

    private ParticleLight() {
    }

    /** Start of a particle pass (render thread). */
    public static void begin(ClientLevel lvl) {
        active = false;
        if (!Feature.PARTICLE_LIGHT.on() || lvl == null || (ready <= 0 && !ready())) {
            return;
        }
        level = lvl;
        count = 0;
        if (++stamp == Integer.MAX_VALUE) {
            java.util.Arrays.fill(stamps, 0);
            stamp = 1;
        }
        active = true;
    }

    public static void end() {
        active = false;
        level = null;
    }

    public static boolean active(ClientLevel lvl) {
        return active && lvl == level && RenderSystem.isOnRenderThread();
    }

    /** {@code Particle.getLightColor}'s base body for a particle at (x, y, z) in the pass's level. */
    public static int light(double x, double y, double z) {
        int bx = Mth.floor(x);
        int by = Mth.floor(y);
        int bz = Mth.floor(z);
        lookups++;
        if (bx < -33554432 || bx > 33554431 || bz < -33554432 || bz > 33554431 || by < -2048 || by > 2047) {
            computed++;
            return compute(bx, by, bz); // outside BlockPos.asLong's range: no key
        }
        long key = BlockPos.asLong(bx, by, bz);
        int mask = keys.length - 1;
        int i = (int) HashCommon.mix(key) & mask;
        while (stamps[i] == stamp) {
            if (keys[i] == key) {
                if (checksLeft > 0) {
                    check(values[i], compute(bx, by, bz));
                }
                return values[i];
            }
            i = (i + 1) & mask;
        }
        computed++;
        int v = compute(bx, by, bz);
        keys[i] = key;
        values[i] = v;
        stamps[i] = stamp;
        if (++count * 2 > keys.length) {
            grow();
        }
        return v;
    }

    /** Vanilla's body with a fresh position, exactly as {@code Particle.getLightColor} does it. */
    private static int compute(int bx, int by, int bz) {
        BlockPos pos = new BlockPos(bx, by, bz);
        return level.hasChunkAt(pos) ? LevelRenderer.getLightColor(level, pos) : 0;
    }

    private static int checksLeft = 512;
    public static long verified;
    public static long mismatches;

    private static void check(int shared, int ref) {
        checksLeft--;
        verified++;
        if (shared != ref) {
            mismatches++;
            active = false;
            Guard.disable(Feature.PARTICLE_LIGHT, "shared light differs from vanilla: " + shared + " vs " + ref);
        } else if (checksLeft == 0) {
            ee.vance.antimatter.core.Log.info("Particle light: first 512 shared values matched vanilla");
        }
    }

    private static void grow() {
        if (keys.length >= 1 << 20) {
            // very large passes: start over (values are recomputed, never wrong)
            if (++stamp == Integer.MAX_VALUE) {
                java.util.Arrays.fill(stamps, 0);
                stamp = 1;
            }
            count = 0;
            return;
        }
        long[] ok = keys;
        int[] ov = values;
        int[] os = stamps;
        int n = ok.length * 2;
        keys = new long[n];
        values = new int[n];
        stamps = new int[n];
        int mask = n - 1;
        for (int j = 0; j < ok.length; j++) {
            if (os[j] == stamp) {
                int i = (int) HashCommon.mix(ok[j]) & mask;
                while (stamps[i] == stamp) {
                    i = (i + 1) & mask;
                }
                keys[i] = ok[j];
                values[i] = ov[j];
                stamps[i] = stamp;
            }
        }
    }

    private static synchronized boolean ready() {
        if (ready != 0) {
            return ready > 0;
        }
        String own = Foreign.touching("net.minecraft.client.particle.Particle", Set.of("getLightColor"));
        if (own != null) {
            ready = -1;
            Guard.disable(Feature.PARTICLE_LIGHT, "another mod changes particle light (" + own + ")");
            return false;
        }
        ready = 1;
        return true;
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "particle light %s: %d lookups, %d computed (%.0f%% shared), %d checked against vanilla, %d differed",
                ready < 0 || !Feature.PARTICLE_LIGHT.on() ? "off" : "on", lookups, computed, lookups == 0 ? 0.0 : 100.0 * (lookups - computed) / lookups, verified, mismatches);
    }
}
