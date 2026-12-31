package ee.vance.antimatter.mixin.biometree;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Guard;
import ee.vance.antimatter.join.BiomeTree;
import net.minecraft.world.level.biome.Climate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.function.Function;

/** join.biomeTree: the biome search tree built on precomputed numbers (see {@link BiomeTree}). */
@Mixin(targets = "net.minecraft.world.level.biome.Climate$RTree")
public abstract class BiomeTreeMixin {
    private static final Function<Object, Climate.Parameter[]> SPACE = n -> ((BiomeTreeNodeAccess) n).antimatter$space();

    @Inject(method = "build", at = @At("HEAD"), cancellable = true)
    private static void antimatter$build(int paramSpaceSize, List<?> children, int perNode, CallbackInfoReturnable<Object> cir) {
        if (perNode != 19 || children.size() <= 19 || !BiomeTree.usable()) {
            return;
        }
        Object tree;
        try {
            tree = BiomeTree.build(paramSpaceSize, children, SPACE);
        } catch (Throwable t) {
            Guard.fail(Feature.JOIN_BIOME_TREE, t);
            return;
        }
        if (tree != null) {
            cir.setReturnValue(tree);
        }
    }

    @WrapMethod(method = "buildParameterSpace")
    private static List<Climate.Parameter> antimatter$box(List<?> children, Operation<List<Climate.Parameter>> original) {
        return BiomeTree.box(children, SPACE, original);
    }
}
