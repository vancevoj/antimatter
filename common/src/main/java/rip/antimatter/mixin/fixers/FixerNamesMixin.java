package rip.antimatter.mixin.fixers;

import com.mojang.datafixers.DSL;
import com.mojang.datafixers.types.Type;
import rip.antimatter.core.Feature;
import rip.antimatter.memory.Fixers;
import net.minecraft.util.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** While the game registers its mobs and block entities it asks the converters for each name, only to log a missing one. */
@Mixin(Util.class)
public abstract class FixerNamesMixin {
    @Inject(method = "fetchChoiceType", at = @At("HEAD"), cancellable = true)
    private static void antimatter$noCheck(DSL.TypeReference reference, String name, CallbackInfoReturnable<Type<?>> cir) {
        if (Feature.MEM_FIXERS.on() && !Fixers.made()) cir.setReturnValue(null);
    }
}
