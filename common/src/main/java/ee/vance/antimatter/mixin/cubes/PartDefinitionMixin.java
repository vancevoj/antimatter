package ee.vance.antimatter.mixin.cubes;

import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.core.Solo;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.PartDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

import java.util.Map;

/** Most parts of a model have no parts of their own: they share one empty table. Not next to other mods: one may add a part to a finished model. */
@Mixin(PartDefinition.class)
public abstract class PartDefinitionMixin {
    @ModifyArg(method = "bake", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/geom/ModelPart;<init>(Ljava/util/List;Ljava/util/Map;)V"), index = 1)
    private Map<String, ModelPart> antimatter$none(Map<String, ModelPart> children) {
        return Feature.MEM_CUBES.on() && children.isEmpty() && Solo.alone() ? Map.of() : children;
    }
}
