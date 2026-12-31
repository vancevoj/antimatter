package ee.vance.antimatter.mixin.model;

import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.List;
import java.util.Map;

/** The fast model walk reads a part's cubes and children exactly where vanilla's render reads them. */
@Mixin(ModelPart.class)
public interface ModelPartAccess {
    @Accessor("cubes")
    List<ModelPart.Cube> antimatter$cubes();

    @Accessor("children")
    Map<String, ModelPart> antimatter$children();
}
