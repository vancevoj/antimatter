package ee.vance.antimatter.mixin.cubes;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import ee.vance.antimatter.core.Feature;
import ee.vance.antimatter.memory.SharedCube;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDefinition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/**
 * A finished cube of an entity model never changes: only the part it belongs to is moved. Every renderer made its own
 * from the same definition (each mob, its armor layers, and the renderers of every core of the crowd); now they share it.
 */
@Mixin(CubeDefinition.class)
public abstract class CubeDefinitionMixin {
    @Unique private SharedCube antimatter$shared;

    @WrapMethod(method = "bake")
    private ModelPart.Cube antimatter$once(int texScaleX, int texScaleY, Operation<ModelPart.Cube> original) {
        if (!Feature.MEM_CUBES.on()) return original.call(texScaleX, texScaleY);
        SharedCube s = antimatter$shared;
        if (s == null || s.u() != texScaleX || s.v() != texScaleY) antimatter$shared = s = new SharedCube(texScaleX, texScaleY, original.call(texScaleX, texScaleY));
        return s.cube();
    }
}
