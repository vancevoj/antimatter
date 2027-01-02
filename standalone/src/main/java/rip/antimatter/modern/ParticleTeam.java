package rip.antimatter.modern;

import rip.antimatter.core.Feature;
import rip.antimatter.sim.ForeignMixins;
import net.minecraft.CrashReport;
import net.minecraft.ReportedException;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleGroup;
import net.minecraft.client.particle.QuadParticleGroup;

import java.util.Arrays;
import java.util.Collection;
import java.util.Set;

/**
 * Many particles tick on several cores. A particle that only moves itself (its own numbers, its own random numbers, the
 * blocks around it) does not care who else ticks at the same time. All of those are done first, together; then the
 * game's own loop goes on as always, finds them done, and ticks the rest (drops that land and make a sound, sparks that
 * leave a trail) in its order.
 */
public final class ParticleTeam {
    private static final int FEWEST = 400, PIECE = 96;
    /** Looked through in 1.21.11, whole names because a loader's game may have others: their tick and move touch nothing but themselves and only read the level. */
    private static final Set<String> ALONE = Set.of("net.minecraft.client.particle.AshParticle", "net.minecraft.client.particle.AttackSweepParticle", "net.minecraft.client.particle.BlockMarker", "net.minecraft.client.particle.BreakingItemParticle",
            "net.minecraft.client.particle.BubbleParticle", "net.minecraft.client.particle.BubblePopParticle", "net.minecraft.client.particle.CampfireSmokeParticle", "net.minecraft.client.particle.CritParticle",
            "net.minecraft.client.particle.DragonBreathParticle", "net.minecraft.client.particle.DustColorTransitionParticle", "net.minecraft.client.particle.DustParticle",
            "net.minecraft.client.particle.DustPlumeParticle", "net.minecraft.client.particle.EndRodParticle", "net.minecraft.client.particle.ExplodeParticle",
            "net.minecraft.client.particle.FallingDustParticle", "net.minecraft.client.particle.FallingLeavesParticle", "net.minecraft.client.particle.FireflyParticle",
            "net.minecraft.client.particle.FlameParticle", "net.minecraft.client.particle.FlyStraightTowardsParticle", "net.minecraft.client.particle.FlyTowardsPositionParticle",
            "net.minecraft.client.particle.GlowParticle", "net.minecraft.client.particle.GustParticle", "net.minecraft.client.particle.HeartParticle", "net.minecraft.client.particle.HugeExplosionParticle",
            "net.minecraft.client.particle.LargeSmokeParticle", "net.minecraft.client.particle.NoteParticle", "net.minecraft.client.particle.PortalParticle",
            "net.minecraft.client.particle.ReversePortalParticle", "net.minecraft.client.particle.SculkChargeParticle", "net.minecraft.client.particle.SculkChargePopParticle",
            "net.minecraft.client.particle.ShriekParticle", "net.minecraft.client.particle.SmokeParticle", "net.minecraft.client.particle.SnowflakeParticle", "net.minecraft.client.particle.SonicBoomParticle",
            "net.minecraft.client.particle.SpellParticle", "net.minecraft.client.particle.SpitParticle", "net.minecraft.client.particle.SplashParticle", "net.minecraft.client.particle.SquidInkParticle",
            "net.minecraft.client.particle.SuspendedParticle", "net.minecraft.client.particle.SuspendedTownParticle", "net.minecraft.client.particle.TerrainParticle",
            "net.minecraft.client.particle.TotemParticle", "net.minecraft.client.particle.TrailParticle", "net.minecraft.client.particle.TrialSpawnerDetectionParticle",
            "net.minecraft.client.particle.WakeParticle", "net.minecraft.client.particle.WaterCurrentDownParticle", "net.minecraft.client.particle.WhiteAshParticle",
            "net.minecraft.client.particle.WhiteSmokeParticle");
    private static final ClassValue<Boolean> KNOWN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> c) {
            String n = c.getName();
            if (!ALONE.contains(n)) return false;
            for (Class<?> k = c; k != Object.class; k = k.getSuperclass()) synchronized (ParticleTeam.class) { // another mod's addition may do anything
                if (ForeignMixins.touching(k.getName(), Set.of("tick", "move", "remove", "setSpriteFromAge", "setSprite", "setAlpha", "setPos", "setSize", "setBoundingBox", "setLocationFromBoundingbox")) != null) return false;
            }
            return true;
        }
    };

    private static Particle[] all = new Particle[1024];
    private static int now;
    private static long done;

    private ParticleTeam() {
    }

    /** Before the game ticks its particles. */
    public static void before(Collection<ParticleGroup<?>> groups) {
        now++;
        if (!Feature.PARTICLE_TEAM.on() || !Team.there()) return;
        int n = 0;
        for (ParticleGroup<?> g : groups) if (g.getClass() == QuadParticleGroup.class) n += g.size();
        if (n < FEWEST) return;
        if (all.length < n) all = new Particle[n + n / 2];
        int count = 0;
        for (ParticleGroup<?> g : groups) {
            if (g.getClass() != QuadParticleGroup.class) continue;
            // A collision query can create a shulker box block entity, mutating the chunk's map.
            // Leave physical particles and direct shape queries to the normal client loop.
            for (Particle p : g.particles) if (!p.hasPhysics && KNOWN.get(p.getClass())) all[count++] = p;
        }
        if (count < FEWEST) {
            Arrays.fill(all, 0, count, null);
            return;
        }
        int total = count;
        rip.antimatter.fx.ParticleCollide.tickBegin(); // its hook at the same place may come after this one
        try {
            Team.run((total + PIECE - 1) / PIECE, i -> piece(i * PIECE, Math.min(total, (i + 1) * PIECE)));
        } finally {
            Arrays.fill(all, 0, total, null);
        }
        done += total;
    }

    private static void piece(int from, int to) {
        int tick = now;
        for (int i = from; i < to; i++) {
            Particle p = all[i];
            try {
                p.tick();
            } catch (Throwable t) {
                CrashReport report = CrashReport.forThrowable(t, "Ticking Particle");
                report.addCategory("Particle being ticked").setDetail("Particle", p::toString).setDetail("Particle Type", p.getGroup()::toString);
                throw new ReportedException(report);
            }
            p.antimatter$ticked = tick;
        }
    }

    /** In the game's loop: this particle has had its tick. */
    public static boolean had(Particle p) {
        return p.antimatter$ticked == now;
    }
}
