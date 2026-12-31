package ee.vance.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.parrot.Parrot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/**
 * NeoForge takes the sounds a parrot imitates from data that the server sends. A server without NeoForge sends none, and now and then
 * a parrot asks for one of them: the game ends with "Bound must be positive". Then it makes its own sound instead.
 */
@Mixin(Parrot.class)
abstract class ParrotSoundMixin {
    @WrapOperation(method = "getAmbient", require = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Util;getRandom(Ljava/util/List;Lnet/minecraft/util/RandomSource;)Ljava/lang/Object;"))
    private static Object antimatter$itsOwn(List<?> sounds, RandomSource random, Operation<Object> game) {
        return sounds.isEmpty() ? SoundEvents.PARROT_AMBIENT : game.call(sounds, random);
    }
}
