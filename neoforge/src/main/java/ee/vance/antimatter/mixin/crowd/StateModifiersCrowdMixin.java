package ee.vance.antimatter.mixin.crowd;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.modern.OnceTable;
import net.neoforged.neoforge.client.renderstate.RenderStateExtensions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.function.Function;

/**
 * NeoForge notes for every kind of renderer what mods add to its render states, in a table for one thread. The crowd
 * reads entities on several cores: when some of them met new kinds at the same moment, the table broke, and looking
 * something up in it never ended. The game stood still for good.
 */
@Mixin(value = RenderStateExtensions.class, remap = false)
abstract class StateModifiersCrowdMixin {
    @Unique private static final OnceTable<Object, Object> antimatter$kinds = new OnceTable<>();

    @WrapOperation(method = "onUpdateEntityRenderState", at = @At(value = "INVOKE", target = "Ljava/util/Map;computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;"))
    private static Object antimatter$one(Map<Object, Object> table, Object kind, Function<Object, Object> make, Operation<Object> neoforge) {
        return antimatter$kinds.get(kind, k -> neoforge.call(table, k, make));
    }
}
