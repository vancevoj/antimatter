package ee.vance.antimatter.mixin.settings;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import ee.vance.antimatter.early.FpsCap;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.function.IntFunction;
import java.util.function.ToIntFunction;

/** Max Framerate goes up to 1000. */
@Mixin(Options.class)
abstract class FpsCapOptionMixin {
    /** The slider that is made right now is that of the limit: the only one from 1 to 26. */
    @Unique private boolean antimatter$cap;

    @ModifyExpressionValue(method = "<init>", at = @At(value = "NEW", target = "(II)Lnet/minecraft/client/OptionInstance$IntRange;"))
    private OptionInstance.IntRange antimatter$places(OptionInstance.IntRange range) {
        antimatter$cap = range.minInclusive() == 1 && range.maxInclusive() == 26;
        return antimatter$cap ? new OptionInstance.IntRange(1, FpsCap.steps()) : range;
    }

    @ModifyArg(method = "<init>", index = 0, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance$IntRange;xmap(Ljava/util/function/IntFunction;Ljava/util/function/ToIntFunction;Z)Lnet/minecraft/client/OptionInstance$SliderableValueSet;"))
    private IntFunction<?> antimatter$value(IntFunction<?> own) {
        return antimatter$cap ? (IntFunction<Integer>) FpsCap::value : own;
    }

    @ModifyArg(method = "<init>", index = 1, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance$IntRange;xmap(Ljava/util/function/IntFunction;Ljava/util/function/ToIntFunction;Z)Lnet/minecraft/client/OptionInstance$SliderableValueSet;"))
    private ToIntFunction<?> antimatter$step(ToIntFunction<?> own) {
        return antimatter$cap ? (ToIntFunction<Integer>) FpsCap::step : own;
    }

    /** What is taken from options.txt. */
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/Codec;intRange(II)Lcom/mojang/serialization/Codec;", remap = false))
    private Codec<Integer> antimatter$stored(int least, int most, Operation<Codec<Integer>> original) {
        return original.call(least, least == FpsCap.LEAST && most == FpsCap.UNLIMITED ? FpsCap.MOST : most);
    }
}
