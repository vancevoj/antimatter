package ee.vance.antimatter.mixin.ambient;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.ambient.AmbientBiomes;
import ee.vance.antimatter.core.Feature;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The biome lookup in the random block ambience pass, skipped while it cannot return an ambient particle biome. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelAmbientMixin {
    @WrapOperation(method = "doAnimateTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;getBiome(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/Holder;"))
    private Holder<Biome> antimatter$ambientBiome(ClientLevel level, BlockPos pos, Operation<Holder<Biome>> original) {
        if (Feature.AMBIENT_BIOMES.on()) {
            Holder<Biome> h = AmbientBiomes.skip(level);
            if (h != null) {
                return h;
            }
        }
        return original.call(level, pos);
    }
}
