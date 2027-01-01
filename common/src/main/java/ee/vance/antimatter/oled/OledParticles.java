package ee.vance.antimatter.oled;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.oledthings.FrustumSkyAccess;
import ee.vance.antimatter.mixin.oledthings.ParticleOledAccess;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;

/**
 * OLED particles ({@code oled.particles}), the draw side: a particle NeoForge's view test keeps is still skipped
 * (not built, not lit, not drawn) when {@link OledView} proves no sight line reaches it this frame.
 *
 * <p>The box tested is the particle's own render box (what NeoForge tests) stretched over where it is drawn this
 * frame: particles are drawn between last tick's position and this tick's, and vanilla's quad box is centred on
 * this tick's only, so the box is grown by the step and by half its size again for the quad's rotated corners.
 */
public final class OledParticles {
    private static long tested;
    private static long hidden;

    private OledParticles() {
    }

    /** Use the same six bounds for the frustum and the conservative occlusion test.
     * Respect custom box and frustum implementations that override the normal methods. */
    public static boolean visible(Particle p, AABB box, double extra, Frustum view) {
        if (view.getClass() != Frustum.class || box.getClass() != AABB.class
                || !(view instanceof FrustumSkyAccess plain) || !(extra >= 0)) {
            AABB extent = box.inflate(extra);
            return view.isVisible(extent) && !hidden(p, extent);
        }
        double x0 = box.minX - extra, y0 = box.minY - extra, z0 = box.minZ - extra;
        double x1 = box.maxX + extra, y1 = box.maxY + extra, z1 = box.maxZ + extra;
        return plain.antimatter$oledCube(x0, y0, z0, x1, y1, z1)
                && !hidden(p, x0, y0, z0, x1, y1, z1);
    }

    public static boolean hidden(Particle p, AABB box) {
        return !box.antimatter$isInfinite()
                && hidden(p, box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    private static boolean hidden(Particle p, double x0, double y0, double z0, double x1, double y1, double z1) {
        if (!Feature.OLED_PARTICLES.on()) return false;
        try {
            tested++;
            ParticleOledAccess a = (ParticleOledAccess) p;
            double dx = a.antimatter$xo() - a.antimatter$x();
            double dy = a.antimatter$yo() - a.antimatter$y();
            double dz = a.antimatter$zo() - a.antimatter$z();
            double gx = (x1 - x0) * 0.5 + 0.05;
            double gy = (y1 - y0) * 0.5 + 0.05;
            double gz = (z1 - z0) * 0.5 + 0.05;
            boolean h = OledView.hidden(x0 + Math.min(0, dx) - gx, y0 + Math.min(0, dy) - gy, z0 + Math.min(0, dz) - gz,
                    x1 + Math.max(0, dx) + gx, y1 + Math.max(0, dy) + gy, z1 + Math.max(0, dz) + gz, 64);
            if (h) {
                hidden++;
            }
            return h;
        } catch (Throwable t) {
            Guard.fail(Feature.OLED_PARTICLES, t);
            return false;
        }
    }

    public static String stats() {
        return String.format(java.util.Locale.ROOT, "oled particles %s: %d of %d particles in view not drawn (no sight line)",
                Feature.OLED_PARTICLES.on() ? "on" : "off", hidden, tested);
    }
}
