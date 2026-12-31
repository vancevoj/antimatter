package ee.vance.antimatter.mixin.oledthings;

import net.minecraft.client.particle.Particle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Where the particle was last tick and is now (it is drawn between the two). */
@Mixin(Particle.class)
public interface ParticleOledAccess {
    @Accessor("xo")
    double antimatter$xo();

    @Accessor("yo")
    double antimatter$yo();

    @Accessor("zo")
    double antimatter$zo();

    @Accessor("x")
    double antimatter$x();

    @Accessor("y")
    double antimatter$y();

    @Accessor("z")
    double antimatter$z();
}
