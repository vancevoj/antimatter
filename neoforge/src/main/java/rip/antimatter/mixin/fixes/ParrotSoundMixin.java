package rip.antimatter.mixin.fixes;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.parrot.Parrot;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** 26.3 indexes the combined imitation list directly. Stop before calling nextInt with an empty list. */
@Mixin(Parrot.class)
abstract class ParrotSoundMixin {
    @Inject(method = "getAmbient", at = @At(value = "INVOKE", target = "Ljava/util/List;size()I"),
            cancellable = true, require = 1)
    private static void antimatter$itsOwn(Level level, RandomSource random, CallbackInfoReturnable<SoundEvent> result,
                                          @Local List<?> sounds) {
        if (sounds.isEmpty()) result.setReturnValue(SoundEvents.PARROT_AMBIENT);
    }
}
