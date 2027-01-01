package ee.vance.antimatter.oled;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.mixin.oledthings.ParticleOledAccess;
import net.minecraft.client.particle.Particle;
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

    public static boolean hidden(Particle p, AABB box) {
        if (!Feature.OLED_PARTICLES.on() || box.antimatter$isInfinite()) {
            return false;
        }
        try {
            tested++;
            ParticleOledAccess a = (ParticleOledAccess) p;
            double dx = a.antimatter$xo() - a.antimatter$x();
            double dy = a.antimatter$yo() - a.antimatter$y();
            double dz = a.antimatter$zo() - a.antimatter$z();
            double gx = box.getXsize() * 0.5 + 0.05;
            double gy = box.getYsize() * 0.5 + 0.05;
            double gz = box.getZsize() * 0.5 + 0.05;
            boolean h = OledView.hidden(box.minX + Math.min(0, dx) - gx, box.minY + Math.min(0, dy) - gy, box.minZ + Math.min(0, dz) - gz,
                    box.maxX + Math.max(0, dx) + gx, box.maxY + Math.max(0, dy) + gy, box.maxZ + Math.max(0, dz) + gz, 64);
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
