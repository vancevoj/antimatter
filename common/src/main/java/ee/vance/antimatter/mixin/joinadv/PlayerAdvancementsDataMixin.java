package ee.vance.antimatter.mixin.joinadv;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.UnboundedMapCodec;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.join.LinearMapCodec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Function;

/** The player's advancement file is decoded with the linear-time map codec (same result as vanilla's). */
@Mixin(targets = "net.minecraft.server.PlayerAdvancements$Data")
public abstract class PlayerAdvancementsDataMixin {
    @SuppressWarnings({"rawtypes", "unchecked"})
    @WrapOperation(method = "<clinit>", at = @At(value = "INVOKE", target = "Lcom/mojang/serialization/codecs/UnboundedMapCodec;xmap(Ljava/util/function/Function;Ljava/util/function/Function;)Lcom/mojang/serialization/Codec;"))
    private static Codec antimatter$linear(UnboundedMapCodec map, Function to, Function from, Operation<Codec> op) {
        if (!Feature.JOIN_ADVANCEMENTS.on()) {
            return op.call(map, to, from);
        }
        return new LinearMapCodec<>(map, Feature.JOIN_ADVANCEMENTS).xmap(to, from);
    }
}
