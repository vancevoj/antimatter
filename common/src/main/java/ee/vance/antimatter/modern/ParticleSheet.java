package ee.vance.antimatter.modern;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.SingleQuadParticle;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.state.level.QuadParticleRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;

import java.util.Arrays;
import java.util.Locale;
import java.util.Queue;
import java.util.Set;

/**
 * What a frame needs to know of all particles, noted down once per tick ({@code render.particleFast}). A particle
 * changes when the client ticks, 20 times a second; the game asks every one of them for everything in every frame:
 * where it is (each a trip to memory), its picture, colour, layer and light. Here a list of plain numbers is made after
 * each tick. A frame tests the positions in it against the view and moves the visible ones between their last two
 * places, with the game's own arithmetic. What does change with every frame (a flame's size and glow) is still asked,
 * and particles that draw themselves in a way of their own, or belong to a mod, are the game's as before, in their
 * place in the order. The first frames, and now and then one later, are compared with the game's own. Render thread.
 */
public final class ParticleSheet {
    private static final int CHECKS = 24;
    private static final byte UNREAD = 0, PLAIN = 1, SIZE = 2, LIGHT = 4, ROLL = 8, OWN = 16;
    private static final Set<String> GROWS = Set.of("BaseAshSmokeParticle", "CritParticle", "DragonBreathParticle", "DustParticleBase", "FallingDustParticle", "HeartParticle", "NoteParticle", "PlayerCloudParticle", "TrialSpawnerDetectionParticle");
    private static final Set<String> STEADY = Set.of("Particle", "AttackSweepParticle", "DripParticle", "EmissiveRisingParticle", "FlyStraightTowardsParticle", "FlyTowardsPositionParticle", "GustParticle", "HugeExplosionParticle", "LavaParticle", "PortalParticle", "SculkChargeParticle", "SculkChargePopParticle", "SimpleAnimatedParticle", "TrailParticle", "TrialSpawnerDetectionParticle");
    /** Goes up whenever particles moved, came or went. */
    private static int changes = 1;
    /** Goes up whenever light or blocks changed somewhere. */
    private static int lights = 1;
    private static int frames;
    private static long seen, own, sheets, checked;

    private int made, n;
    private SingleQuadParticle[] who = new SingleQuadParticle[0];
    private double[] at = new double[0];
    private float[] look = new float[0];
    private int[] color = new int[0], light = new int[0], lit = new int[0];
    private byte[] kind = new byte[0], layer = new byte[0];
    private SingleQuadParticle.Layer[] layers = new SingleQuadParticle.Layer[8];
    private QuadParticleRenderState.Storage[] stores = new QuadParticleRenderState.Storage[8];
    private int layerCount;
    private QuadParticleRenderState state;
    private final Quaternionf turn = new Quaternionf();

    public static void changed() {
        changes++;
    }

    public static void lightChanged() {
        lights++;
    }

    public static boolean on() {
        return Feature.PARTICLE_FAST.on();
    }

    /** SIZE: asks for its size in every frame; GROWS: only while it is young; LIGHT: glows more or less in every frame; OWN: the game's way. */
    private static final int GROWING = 32;
    private static final ClassValue<Integer> CLASSES = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> c) {
            for (Class<?> x = c; x != SingleQuadParticle.class; x = x.getSuperclass()) {
                if (x == null || !x.getName().startsWith("net.minecraft.client.particle.")) return (int) OWN;
                for (var m : x.getDeclaredMethods()) if (m.getName().equals("extract") || m.getName().equals("extractRotatedQuad") || m.getName().equals("getFacingCameraMode")) return (int) OWN;
            }
            Class<?> size = where(c, "getQuadSize"), glow = where(c, "getLightCoords");
            return PLAIN | (size == SingleQuadParticle.class ? 0 : GROWS.contains(size.getSimpleName()) ? GROWING : SIZE) | (STEADY.contains(glow.getSimpleName()) ? 0 : LIGHT);
        }

        private Class<?> where(Class<?> c, String method) {
            for (Class<?> x = c; x != Object.class; x = x.getSuperclass()) for (var m : x.getDeclaredMethods()) if (m.getName().equals(method) && !m.isBridge()) return x;
            throw new IllegalStateException(method);
        }
    };

    /** QuadParticleGroup.extractRenderState without its loop. */
    public void read(Queue<SingleQuadParticle> particles, QuadParticleRenderState into, Frustum view, Camera camera, float partial) {
        frames++;
        boolean check = checked < CHECKS || (frames & 0xfff) == 0;
        if (check) lights++;
        if (made != changes || n != particles.size()) list(particles);
        if (state != into) {
            state = into;
            Arrays.fill(stores, null);
        }
        var pos = camera.position();
        double cx = pos.x(), cy = pos.y(), cz = pos.z();
        Quaternionfc q = camera.rotation();
        float qx = q.x(), qy = q.y(), qz = q.z(), qw = q.w();
        double alpha = partial;
        for (int i = 0, k = 0; i < n; i++, k += 6) {
            if (!view.pointInFrustum(at[k], at[k + 1], at[k + 2])) continue;
            seen++;
            byte what = kind[i];
            if (what == UNREAD) what = learn(i);
            if (what == OWN) {
                own++;
                who[i].extract(into, camera, partial);
                continue;
            }
            float size, x = (float) (Mth.lerp(alpha, at[k + 3], at[k]) - cx), y = (float) (Mth.lerp(alpha, at[k + 4], at[k + 1]) - cy), z = (float) (Mth.lerp(alpha, at[k + 5], at[k + 2]) - cz);
            int l = i * 5, glow;
            SingleQuadParticle p = null;
            if (what == PLAIN) {
                size = look[l];
                glow = lit[i] == lights ? light[i] : light(i, partial);
            } else {
                p = who[i];
                size = (what & SIZE) != 0 ? p.getQuadSize(partial) : look[l];
                glow = (what & LIGHT) != 0 ? p.getLightCoords(partial) : lit[i] == lights ? light[i] : light(i, partial);
            }
            QuadParticleRenderState.Storage s = stores[layer[i]];
            if (s == null) s = stores[layer[i]] = into.particles.computeIfAbsent(layers[layer[i]], w -> new QuadParticleRenderState.Storage());
            int at = s.currentParticleIndex;
            if (at >= s.capacity) s.grow();
            float[] f = s.floatValues;
            int o = at * 12;
            f[o] = x;
            f[o + 1] = y;
            f[o + 2] = z;
            if ((what & ROLL) != 0) {
                turn.set(q).rotateZ(Mth.lerp(partial, p.oRoll, p.roll));
                f[o + 3] = turn.x;
                f[o + 4] = turn.y;
                f[o + 5] = turn.z;
                f[o + 6] = turn.w;
            } else {
                f[o + 3] = qx;
                f[o + 4] = qy;
                f[o + 5] = qz;
                f[o + 6] = qw;
            }
            f[o + 7] = size;
            f[o + 8] = look[l + 1];
            f[o + 9] = look[l + 2];
            f[o + 10] = look[l + 3];
            f[o + 11] = look[l + 4];
            int[] v = s.intValues;
            v[at * 2] = color[i];
            v[at * 2 + 1] = glow;
            s.currentParticleIndex = at + 1;
            into.particleCount++;
        }
        if (check) check(particles, into, view, camera, partial);
    }

    private void list(Queue<SingleQuadParticle> particles) {
        made = changes;
        sheets++;
        int size = particles.size();
        if (size > who.length || size < who.length / 8) {
            int room = Math.max(256, size + size / 2);
            who = new SingleQuadParticle[room];
            at = new double[room * 6];
            look = new float[room * 5];
            color = new int[room];
            light = new int[room];
            lit = new int[room];
            kind = new byte[room];
            layer = new byte[room];
        } else {
            Arrays.fill(kind, 0, size, UNREAD);
            Arrays.fill(lit, 0, size, 0);
            if (n > size) Arrays.fill(who, size, n, null);
        }
        n = 0;
        particles.forEach(p -> {
            int i = n++, k = i * 6;
            who[i] = p;
            at[k] = p.x;
            at[k + 1] = p.y;
            at[k + 2] = p.z;
        });
    }

    /** Seen for the first time since the last tick. */
    private byte learn(int i) {
        SingleQuadParticle p = who[i];
        int c = CLASSES.get(p.getClass());
        if (c == OWN) return kind[i] = OWN;
        int k = i * 6, l = i * 5;
        at[k + 3] = p.xo;
        at[k + 4] = p.yo;
        at[k + 5] = p.zo;
        boolean grows = (c & SIZE) != 0 || (c & GROWING) != 0 && !((float) p.age / p.lifetime * 32.0F >= 1.0F);
        look[l] = p.quadSize;
        look[l + 1] = p.getU0();
        look[l + 2] = p.getU1();
        look[l + 3] = p.getV0();
        look[l + 4] = p.getV1();
        color[i] = ARGB.colorFromFloat(p.alpha, p.rCol, p.gCol, p.bCol);
        SingleQuadParticle.Layer of = p.getLayer();
        int s = 0;
        while (s < layerCount && layers[s] != of) s++;
        if (s == layerCount) {
            if (s == 127) return kind[i] = OWN;
            if (s == layers.length) {
                layers = Arrays.copyOf(layers, s * 2);
                stores = Arrays.copyOf(stores, s * 2);
            }
            layers[s] = of;
            layerCount++;
        }
        layer[i] = (byte) s;
        return kind[i] = (byte) (PLAIN | (grows ? SIZE : 0) | c & LIGHT | (p.roll != 0.0F ? ROLL : 0));
    }

    private int light(int i, float partial) {
        lit[i] = lights;
        return light[i] = who[i].getLightCoords(partial);
    }

    private void check(Queue<SingleQuadParticle> particles, QuadParticleRenderState ours, Frustum view, Camera camera, float partial) {
        if (ours.isEmpty()) return;
        checked++;
        QuadParticleRenderState game = new QuadParticleRenderState();
        for (SingleQuadParticle p : particles) if (view.pointInFrustum(p.x, p.y, p.z)) p.extract(game, camera, partial);
        String wrong = game.particleCount == ours.particleCount ? null : game.particleCount + " particles, not " + ours.particleCount;
        for (var e : game.particles.entrySet()) {
            QuadParticleRenderState.Storage a = e.getValue(), b = ours.particles.get(e.getKey());
            int m = a.currentParticleIndex;
            if (b == null || b.currentParticleIndex != m) wrong = "another number in " + e.getKey();
            else if (!Arrays.equals(a.floatValues, 0, m * 12, b.floatValues, 0, m * 12)) wrong = "another place, size or picture in " + e.getKey();
            else if (!Arrays.equals(a.intValues, 0, m * 2, b.intValues, 0, m * 2)) wrong = "another colour or light in " + e.getKey();
        }
        if (wrong == null) return;
        ours.clear();
        for (var e : game.particles.entrySet()) ours.particles.put(e.getKey(), e.getValue());
        ours.particleCount = game.particleCount;
        state = null;
        Guard.disable(Feature.PARTICLE_FAST, "particles came out different: " + wrong);
    }

    public static String stats() {
        long f = Math.max(1, frames);
        return String.format(Locale.ROOT, "Particle lists: %s, %d frames from %d lists, %.0f in view each, %.0f of them the game's way, %d frames compared with the game's", on() ? "on" : "off", frames, sheets, (double) seen / f, (double) own / f, checked);
    }
}
