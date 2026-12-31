package ee.vance.antimatter.mixin.lessgarbage;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.frame.CameraFog;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSpecialEffects;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

import java.util.Optional;

/**
 * frame.lessGarbage: a biome's grass and foliage colour without the method reference and the boxed number vanilla's
 * {@code orElseGet} makes on every call (block tints in every mesh build: 7 MB/s on the workers in flight).
 * The override when present, else the colour map's colour, then the grass modifier: vanilla's steps.
 */
@Mixin(Biome.class)
public abstract class BiomeColorMixin {
    @Shadow
    @Final
    private BiomeSpecialEffects specialEffects;

    @Shadow
    private int getGrassColorFromTexture() {
        throw new AssertionError();
    }

    @Shadow
    private int getFoliageColorFromTexture() {
        throw new AssertionError();
    }

    @WrapMethod(method = "getGrassColor")
    private int antimatter$grass(double posX, double posZ, Operation<Integer> original) {
        if (!CameraFog.biomeColors()) {
            return original.call(posX, posZ);
        }
        Optional<Integer> o = this.specialEffects.getGrassColorOverride();
        int i = o.isPresent() ? o.get() : this.getGrassColorFromTexture();
        return this.specialEffects.getGrassColorModifier().modifyColor(posX, posZ, i);
    }

    @WrapMethod(method = "getFoliageColor")
    private int antimatter$foliage(Operation<Integer> original) {
        if (!CameraFog.biomeColors()) {
            return original.call();
        }
        Optional<Integer> o = this.specialEffects.getFoliageColorOverride();
        return o.isPresent() ? o.get() : this.getFoliageColorFromTexture();
    }
}
