package ee.vance.antimatter.mixin.particlelight;

import ee.vance.antimatter.fx.ParticleLight;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.core.BlockPos;
import net.minecraft.util.LightCoordsUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;

/** Particle light read once per block and frame (see {@link ParticleLight}). */
@Mixin(Particle.class)
abstract class ParticleLightMixin {
    @Shadow @Final protected ClientLevel level;
    @Shadow protected double x, y, z;

    /** @author Antimatter
     *  @reason particles crowd into the same blocks */
    @Overwrite
    public int getLightCoords(float partial) {
        if (ParticleLight.active(level)) return ParticleLight.light(x, y, z);
        BlockPos pos = BlockPos.containing(x, y, z);
        return level.hasChunkAt(pos) ? LightCoordsUtil.getLightCoords(level, pos) : 15728640;
    }
}
