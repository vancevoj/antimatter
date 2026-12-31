package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.OnceTable;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import net.neoforged.neoforge.client.model.item.TrimmedArmorModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Function;

/**
 * NeoForge shows trims on every armor item of the game with a model of its own. It makes the layer of a trim when it first
 * sees one, in a table for one thread. The crowd reads armor in item frames, on the ground and in hands on several cores.
 */
@Mixin(value = TrimmedArmorModel.class, remap = false)
abstract class TrimmedArmorCrowdMixin {
    @Unique private final OnceTable<Object, Object> antimatter$trims = new OnceTable<>();

    @WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private Object antimatter$one(Object2ObjectMap<Object, Object> table, Object trim, Function<Object, Object> make, Operation<Object> neoforge) {
        return antimatter$trims.get(trim, k -> neoforge.call(table, k, make));
    }
}
