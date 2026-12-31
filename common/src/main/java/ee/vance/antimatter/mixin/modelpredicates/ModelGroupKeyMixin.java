package ee.vance.antimatter.mixin.modelpredicates;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import ee.vance.antimatter.boot.stage.ModelPredicates;
import net.minecraft.client.renderer.block.model.multipart.Selector;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;

/** Leave baking, variant order, state tests, tint reads and final group assignment to Minecraft. */
@Mixin(targets = "net.minecraft.client.resources.model.BlockStateModelLoader$ModelGroupKey")
public abstract class ModelGroupKeyMixin {
    @WrapOperation(method = "lambda$create$0", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/block/model/multipart/Selector;getPredicate(Lnet/minecraft/world/level/block/state/StateDefinition;)Ljava/util/function/Predicate;"))
    private static Predicate<BlockState> antimatter$predicate(Selector selector, StateDefinition<Block, BlockState> definition,
                                                            Operation<Predicate<BlockState>> original) {
        return ModelPredicates.lookup(selector, definition, original);
    }

    @Inject(method = "getColoringValues", at = @At("HEAD"), cancellable = true)
    private static void antimatter$emptyTints(BlockState state, Collection<Property<?>> properties, CallbackInfoReturnable<List<Object>> cir) {
        if (state != null && ModelPredicates.emptyTints(properties)) {
            cir.setReturnValue(List.of());
        }
    }
}
